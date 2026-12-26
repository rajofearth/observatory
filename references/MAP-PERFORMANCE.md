# Offline map rendering / December 26 host experiments

These are controlled Android View/native Canvas host tests, not a booted Android
emulator, a real-device frame-timing test, or battery measurements. All GPS
records were fictional. Comparing different synthetic route extents would be
invalid, so each pair used the exact same fixture and viewport.

## Experiment 1: line path batching (reverted)

Grouping roads by style reduced the number of Canvas path submissions, but
combined geometry was more expensive on the host. On the earlier mapped
fixture (1,112 cached shapes), 10 warmups + 30 measured draws gave:
- Individual paths: median 6.105 ms wall, 6.119 ms CPU, P90 7.074 ms.
- Batched paths: median 11.017 ms wall, 11.036 ms CPU, P90 18.520 ms.
- Trace-only control also varied (0.609 → 1.005 ms). The map/trace ratio worsened
  rather than showing a credible gain. Grouped paths were reverted, retaining
  the map renderer with separately cached shapes.

## Experiment 2: conservative visible-viewport culling (retained)

The realistic fictional walk fixture contains 2,036 cached native shapes at
the normal viewport. Every shape caches its bounds. At draw time the actual
Canvas clip plus conservative eight-density-pixel overscan rejects geometry
fully outside the visible area before making path submissions. Polygons and
line casing remain individually rendered, so layer and join behavior are
unchanged. Deterministic counts from the real host Canvas clip:

| Map viewport | Before (path draws) | After | Eliminated |
|---|---:|---:|---:|
| Normal | 2,712 | 316 | 88.3% |
| 1.302631× zoom/pan | 2,712 | 229 | 91.6% |

Both A→B and reversed B→A tests produced bit-identical full normal, zoomed and
uncovered map PNGs (zero changed RGB pixels); all marker, coverage and picker
assertions passed.

| Host wall median | Before | After |
|---|---:|---:|
| First normal | 8.324 ms | 7.799 ms |
| First zoomed | 7.926 ms | 4.700 ms |
| First trace-only control | 0.768 ms | 0.475 ms |
| Reverse normal | 9.622 ms | 6.590 ms |
| Reverse zoomed | 5.982 ms | 6.077 ms |
| Reverse trace-only control | 0.854 ms | 0.877 ms |

In the reverse run normal CPU median was 9.525 → 6.602 ms and normal P90
12.129 → 8.157 ms; zoom CPU median 5.989 → 6.095 ms, P90 7.836 → 7.860 ms.
We retain culling for the deterministic reduction in actual submitted work,
repeated normal median improvement, negligible zoom variation and exact pixel
equality, without claiming consistent speedups for every zoom or actual-device performance. The native host benchmark logs and source harness are retained separately. Device-specific performance must be measured on the Android 11 reference handset.

The doc also preserves the unsuccessful experiment as part of the Git history.
