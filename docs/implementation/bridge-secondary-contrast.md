# Light secondary text contrast

Salt UI 3.1.0's original light secondary text/icon token does not reach 4.5:1
on the default light background. The review of beta.9 identified this in the
real discovery and detail previews. `BridgeTheme` is now the common entrance
used by `BridgeApp`, its debug preview and the Paparazzi/Compose fixtures.

Only `SaltDynamicColors.light.subText` is replaced with opaque `#6F6F6F`.
The original light palette is copied rather than rebuilt, preserving the
existing stroke, backgrounds, highlight, primary text, semantic colors and
on-highlight color. The entire original dark palette is retained by reference.
As before, secondary icons use the same secondary token.

For the default `#F3F3F3` opaque background this gives approximately 4.53:1.
The regression test computes contrast against the actual default background,
translucent sub-background composited over that background, and popup; it
also checks every remaining token, an example custom base palette and unchanged
dark palette. The Compose test observes the actual theme token in light,
switches to dark, then back to light without changing primary text.

The unified candidate build and tests must verify these changes; this
independent patch intentionally does not start Gradle while the production
build is running.
