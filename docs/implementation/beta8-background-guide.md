# Beta.8: background playback guidance
Beta.7 importance binding did not eliminate background silence on the reported Xiaomi device.
The user confirmed that changing only the bridge's battery setting to unrestricted was effective.
The next change is an optional manual guidance flow, not a claim of a technical background fix:
- show a first-use announcement on Xiaomi/Redmi/POCO devices, dismissible and not repeated;
- offer a permanent entry in My > Playback & cache; open the bridge's own Android app details
  only after the user clicks the button; never launch a hidden vendor activity or request a
  battery exemption permission, and never change settings automatically;
- if app details cannot open, keep the manual instructions visible; don't assert OEM policy state;
- distinguish the bridge from Salt Player; note that unrestricted may increase battery usage;
- make both cache confirmation surfaces fully opaque independently of the glass page styling.
The previous confirmed signature/package and actual playback implementation are unchanged.

Additional beta.8 scope: discovery list errors retain per-section attribution; list HTTP/business
404 is not shown as an individual song being removed. Artwork diagnostics distinguish current-entry
timing, session mismatch, cooldown, cache hit and late successful preparation without weakening
authorization. The existing player and queue control are unchanged.

Separate follow-up requested by the owner: move the floating Netease entry into Salt Player
13.1.0's native side menu between Settings and About. Static inspection of the user-provided
13.1.0 APK identified that the grouped navigation items are emitted by
`androidx.media3.mc2` (method `Ԩ`), using the host row composable
`androidx.media3.v23.Ԭ`. Settings string id is 0x7f1205c2; About is 0x7f120020.
No menu hook is shipped here because successful static symbol resolution is not proof of
Compose slot-table/runtime safety. Preserve the existing floating entry until native mounting
and rollback have been tested on a matching device.
