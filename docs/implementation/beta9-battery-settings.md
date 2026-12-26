# Battery and background-playback settings follow-up

The first-use suggestion remains optional and once per install on Xiaomi/Redmi/POCO.
It records that the suggestion was offered before the user leaves for Android Settings
so an interrupted process cannot make it into a permanent repeated pop-up. Dismissing
it is not an indication that the power policy was changed. The **My → Background
playback settings** entry is now direct and always present, with an equivalent entry in
Playback & cache. Neither entry depends on the first-use preference or the account.

The panel reads the bridge package's current Android Doze exemption via
`PowerManager.isIgnoringBatteryOptimizations`. It distinguishes exempt, not exempt
and unreadable; it does not interpret any of those values as Xiaomi's independent
"Unrestricted" per-app policy. The visible instructions explain this limitation, the
battery tradeoff, and that the setting is not a universal fix. The panel stays open
after launching settings, refreshes on Activity resume, and provides a manual refresh
button. Status also updates in My on resume. There is no fake switch, exemption
permission, automatic change, background privilege workaround, or private API.

Primary action opens standard Android application details for the bridge's own
package, with the Android battery optimization list as fallback. The standard Android
optimization list is independently accessible; on Xiaomi/Redmi/POCO only the general
MIUI PowerMainActivity is offered as another route, falling back to application
details if the vendor page is missing or inaccessible. PowerDetailActivity is not
launched because its private arguments/export status vary. If both routes fail, the
instructions remain visible and the user can retry or navigate manually.

Cloud regression tests cover the read-only live Android status, null/exception
unreadable status, primary/secondary intents, vendor denial and fallback, double
failure with retry, and opening/dismissing/reopening through My and Playback & cache
even after dismissing first-use guidance. Actual vendor setting changes and playback
behavior remain device tests. No media, private account, or signing device is used.
