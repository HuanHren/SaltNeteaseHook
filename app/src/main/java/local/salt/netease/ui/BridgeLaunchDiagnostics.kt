package local.salt.netease.ui

import local.salt.netease.ui.model.Destination

/** Log only whether optional deep-link fields exist, never the user's query or payload. */
internal fun bridgeLaunchDiagnostic(destination: Destination, detail: String?, query: String?, sheet: String?): String =
    "initial destination=${destination.name} hasDetail=${!detail.isNullOrBlank()} " +
        "hasQuery=${!query.isNullOrBlank()} hasSheet=${!sheet.isNullOrBlank()}"
