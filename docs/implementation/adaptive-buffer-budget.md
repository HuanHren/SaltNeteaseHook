# Adaptive audio read-ahead budget (isolated policy experiment)

Reconstructed after cloud executor rollback from the preserved 6b36618 prototype.
No production path changes or enablement, no media/network/phone access, and the existing
ordinary reader 16 x 256 KiB = 4 MiB cache remains untouched. AdaptiveBufferBudget is a
pure policy, not an allocation or actual measured playback duration.

- Target 24s future unconsumed encoded bytes. Use max of reliable actual authorized
  source bitrate and confirmed consecutive decoder-consumed bytes over a verified
  5–30s playhead interval. Proxy/network reads, metadata probes, lookahead, seek, pause,
  rate changes or discontinuity are not actual consumption evidence. Reset on
  seek/ownership/rate changes, feed unknown if unverified.
- Round to 256 KiB blocks. Per batch cap 1 MiB; separate 16 MiB total speculative
  ahead cap for **one** proven current decoder. Reserve ordinary reader cache, decoder,
  application headroom and in-flight scratch before supplying total ahead allowance.
  Unknown bitrate/allowance conservative 1 MiB; unknown bitrate coverage unknown.
- Low memory 2 MiB cap, critical/unknown pressure zero. If resident exceeds target,
  return required immediate eviction. Seek/revocation/unproven ownership cancel and
  discard all speculative bytes. Caller cancels pending request and invalidates
  stale generation/measurement. Must not evict ordinary reader cache blindly.
- On speculative failure, still-authorized existing buffered bytes may be consumed
  within live memory budget; zero new speculative requests/retries. Revocation
  overrides this and clears bytes. Demand path keeps separate existing error logic.
- Continue small batches only when current owner proven; account for resident plus
  incomplete reservation; single worker, no unbounded backlog. No full-file transfer.
  Capped duration must be reported as limited; estimate is target arithmetic, not
  actual buffered audio duration.

| Synthetic verified rate | Ahead target | Approximate target seconds |
| --- | ---: | ---: |
| 320 kbps | 1 MiB | 26.2 |
| 1.4112 Mbps | 4.25 MiB | 25.3 |
| 2.304 Mbps | 6.75 MiB | 24.6 |
| 4.608 Mbps | 13.25 MiB | 24.1 |
| 9.216 Mbps | 16 MiB (limited) | 14.6 |
| Unknown | 1 MiB | Unknown |

Future integration requires unique runtime proof of current decoder FD ownership,
matching queue/account/entry/source identity and lifecycle, no metadata probes.
Use separately accounted speculative window rather than enlarging global 4 MiB
regular cache; cancel and clear on seek/close/account revocation, measure actual
resident bytes and cancellation latency, and keep no additional memory when disabled.
Short network outages can potentially be mitigated for buffered bytes **while the
bridge remains runnable**; a frozen process cannot serve proxy callbacks. No real-device
stability or 24-second playback guarantee.

Eight pure JVM tests: bitrate adaptation, high-bitrate cap/coverage, measured vs
short sample, unknown bitrate/headroom, low/critical memory and seek/revocation,
allocation/overflow, failure-no-refill, repeated batch planning. No real music,
network or device.
