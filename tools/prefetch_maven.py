"""Small Maven/Gradle-metadata prefetcher for offline builds (Python stdlib only).

Downloads public artifacts into an ignored local Maven repository. It intentionally supports the
exact-version Android dependency graph used by this project, not arbitrary version ranges.
"""

from __future__ import annotations

import json
import http.client
import os
import pathlib
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET


ROOT = pathlib.Path(__file__).resolve().parents[1]
REPO = ROOT / ".gradle-home" / "local-maven"
PROXY = os.environ.get("SALT_MAVEN_PROXY", "http://127.0.0.1:7891")
CENTRAL = "https://repo.maven.apache.org/maven2"
GOOGLE = "https://dl.google.com/dl/android/maven2"
XPOSED = "https://api.xposed.info"
OPENER = urllib.request.build_opener(
    urllib.request.ProxyHandler({"http": PROXY, "https": PROXY})
)
DONE: set[tuple[str, str, str]] = set()
VERSIONS: dict[tuple[str, str], str] = {}


def local_name(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def children(node: ET.Element, name: str) -> list[ET.Element]:
    return [item for item in node if local_name(item.tag) == name]


def child(node: ET.Element | None, name: str) -> ET.Element | None:
    if node is None:
        return None
    return next(iter(children(node, name)), None)


def text(node: ET.Element | None, name: str, default: str = "") -> str:
    target = child(node, name)
    return target.text.strip() if target is not None and target.text else default


def download(url: str, target: pathlib.Path, optional: bool = False) -> bytes | None:
    if target.exists():
        return target.read_bytes()
    target.parent.mkdir(parents=True, exist_ok=True)
    delays = (0, 5, 15, 30, 60, 120)
    for attempt, delay in enumerate(delays):
        if delay:
            time.sleep(delay)
        try:
            with OPENER.open(url, timeout=45) as response:
                data = response.read()
            break
        except urllib.error.HTTPError as error:
            if optional and error.code == 404:
                return None
            if attempt == len(delays) - 1:
                raise
        except (urllib.error.URLError, TimeoutError, ConnectionError, http.client.RemoteDisconnected):
            if attempt == len(delays) - 1:
                raise
    target.write_bytes(data)
    return data


def artifact_base(group: str, artifact: str, version: str) -> tuple[pathlib.Path, str]:
    relative = f"{group.replace('.', '/')}/{artifact}/{version}"
    google = (
        group == "com.android"
        or group.startswith("com.android.")
        or group.startswith("androidx.")
        or group == "com.google.android.material"
    )
    base = GOOGLE if google else CENTRAL
    return REPO / relative, f"{base}/{relative}"


def fetch_pom(group: str, artifact: str, version: str) -> tuple[ET.Element | None, dict[str, str]]:
    directory, url = artifact_base(group, artifact, version)
    name = f"{artifact}-{version}.pom"
    data = download(f"{url}/{name}", directory / name, optional=True)
    if data is None:
        return None, {}
    root = ET.fromstring(data)
    properties = dict(VERSIONS)
    properties.update({
        "project.groupId": group,
        "project.artifactId": artifact,
        "project.version": version,
        "pom.groupId": group,
        "pom.artifactId": artifact,
        "pom.version": version,
    })
    properties_node = child(root, "properties")
    if properties_node is not None:
        for item in properties_node:
            if item.text:
                properties[local_name(item.tag)] = item.text.strip()
    VERSIONS.update(properties)
    return root, properties


def resolve(value: str, properties: dict[str, str]) -> str:
    for _ in range(8):
        if not value.startswith("${"):
            return value
        key = value[2:-1]
        replacement = properties.get(key)
        if replacement is None:
            raise RuntimeError(f"Unresolved Maven property {value}")
        value = replacement
    return value


def dependency_version(node: ET.Element, properties: dict[str, str]) -> str:
    raw = text(node, "version")
    if not raw:
        managed = dependency_management_versions.get((text(node, "groupId"), text(node, "artifactId")))
        if managed is None:
            raise RuntimeError(f"Missing version for {text(node, 'groupId')}:{text(node, 'artifactId')}")
        return managed
    return resolve(raw, properties)


dependency_management_versions: dict[tuple[str, str], str] = {}


def read_dependency_management(root: ET.Element, properties: dict[str, str]) -> None:
    management = child(root, "dependencyManagement")
    dependencies = child(management, "dependencies") if management else None
    if dependencies is None:
        return
    for dependency in children(dependencies, "dependency"):
        group = resolve(text(dependency, "groupId"), properties)
        artifact = resolve(text(dependency, "artifactId"), properties)
        version = dependency_version(dependency, properties)
        dependency_management_versions[(group, artifact)] = version
        if text(dependency, "scope") == "import":
            fetch(group, artifact, version, pom_only=True)


def fetch(group: str, artifact: str, version: str, pom_only: bool = False) -> None:
    key = (group, artifact, version)
    if key in DONE:
        return
    DONE.add(key)
    print(f"Fetching {group}:{artifact}:{version}", flush=True)
    root, properties = fetch_pom(group, artifact, version)
    if root is not None:
        parent = child(root, "parent")
        if parent is not None:
            fetch(text(parent, "groupId"), text(parent, "artifactId"),
                  text(parent, "version"), pom_only=True)
        read_dependency_management(root, properties)
        packaging = text(root, "packaging", "jar")
        if not pom_only and packaging != "pom":
            directory, url = artifact_base(group, artifact, version)
            extension = "aar" if packaging == "aar" else "jar"
            download(f"{url}/{artifact}-{version}.{extension}",
                     directory / f"{artifact}-{version}.{extension}", optional=True)
        dependencies = child(root, "dependencies")
        if dependencies is not None:
            for dependency in children(dependencies, "dependency"):
                if text(dependency, "optional") == "true":
                    continue
                scope = text(dependency, "scope", "compile")
                if scope not in ("compile", "runtime"):
                    continue
                fetch(resolve(text(dependency, "groupId"), properties),
                      resolve(text(dependency, "artifactId"), properties),
                      dependency_version(dependency, properties))
    fetch_module(group, artifact, version, pom_only)


def fetch_module(group: str, artifact: str, version: str, pom_only: bool) -> None:
    directory, url = artifact_base(group, artifact, version)
    name = f"{artifact}-{version}.module"
    data = download(f"{url}/{name}", directory / name, optional=True)
    if data is None:
        return
    document = json.loads(data)
    variants = document.get("variants", [])
    android = [item for item in variants
               if item.get("attributes", {}).get("org.gradle.jvm.environment") == "android"
               and item.get("attributes", {}).get("org.gradle.usage") == "java-runtime"]
    candidates = android or [item for item in variants
                             if "runtime" in item.get("name", "").lower()
                             and "sources" not in item.get("name", "").lower()]
    if not candidates:
        candidates = variants[:1]
    for variant in candidates:
        available = variant.get("available-at")
        if available:
            fetch(available["group"], available["module"], available["version"], pom_only)
            continue
        if not pom_only:
            for file in variant.get("files", []):
                file_url = file["url"]
                download(f"{url}/{file_url}", directory / file_url)
        for dependency in variant.get("dependencies", []):
            required = dependency.get("version", {}).get("requires")
            if required:
                fetch(dependency["group"], dependency["module"], required)


def main() -> None:
    VERSIONS["relaxng.version"] = "2.3.2"
    VERSIONS["istack.version"] = "2.3.2"
    roots = [
        ("com.android.application", "com.android.application.gradle.plugin", "9.5.1"),
        ("com.android.library", "com.android.library.gradle.plugin", "9.5.1"),
        ("org.jetbrains.kotlin.android", "org.jetbrains.kotlin.android.gradle.plugin", "2.4.20"),
        ("org.jetbrains.kotlin.plugin.compose", "org.jetbrains.kotlin.plugin.compose.gradle.plugin", "2.4.20"),
        ("org.jetbrains.kotlin.plugin.serialization", "org.jetbrains.kotlin.plugin.serialization.gradle.plugin", "2.4.20"),
        ("org.jetbrains.compose", "org.jetbrains.compose.gradle.plugin", "1.13.0"),
        ("org.jetbrains.compose.hot-reload", "hot-reload-gradle-plugin", "1.3.0"),
        ("io.github.moriafly", "salt-ui", "3.1.0"),
        ("androidx.activity", "activity-compose", "1.12.2"),
        ("androidx.datastore", "datastore-preferences", "1.2.1"),
        ("androidx.lifecycle", "lifecycle-viewmodel-compose", "2.11.0"),
        ("org.jetbrains.kotlinx", "kotlinx-coroutines-android", "1.11.0"),
        ("org.jetbrains.kotlinx", "kotlinx-coroutines-test", "1.11.0"),
        ("org.jetbrains.kotlinx", "kotlinx-serialization-json", "1.10.0"),
        ("io.coil-kt.coil3", "coil-compose", "3.3.0"),
        ("io.coil-kt.coil3", "coil-network-okhttp", "3.3.0"),
        ("io.ktor", "ktor-client-core", "3.6.3"),
        ("io.ktor", "ktor-client-okhttp", "3.6.3"),
        ("io.ktor", "ktor-client-content-negotiation", "3.6.3"),
        ("io.ktor", "ktor-serialization-kotlinx-json", "3.6.3"),
        ("io.ktor", "ktor-client-mock", "3.6.3"),
        ("com.squareup.okhttp3", "okhttp-android", "5.5.1"),
        ("androidx.compose.ui", "ui-tooling", "1.13.0"),
        ("org.jetbrains.kotlin", "kotlin-test-junit", "2.4.20"),
        ("junit", "junit", "4.13.2"),
        ("org.json", "json", "20240303"),
    ]
    for group, artifact, version in roots:
        fetch(group, artifact, version)
    group, artifact, version = "de.robv.android.xposed", "api", "82"
    directory = REPO / group.replace(".", "/") / artifact / version
    for extension in ("pom", "jar"):
        download(f"{XPOSED}/{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.{extension}",
                 directory / f"{artifact}-{version}.{extension}")
    print(f"Prefetched {len(DONE)} modules into {REPO}")


if __name__ == "__main__":
    sys.exit(main())
