# Visual references
Official sources reviewed for Observatory v0.4, not assets embedded in the app. Visual reference boards were delivered separately.
- [ActivityWatch Android screenshots](https://activitywatch.net/screenshots/)
- [Strava activity details and mapping](https://support.strava.com/en-us/articles/15401981-viewing-activities)
- [GlassWire Android network monitor screenshots](https://www.glasswire.com/glasswire-for-android/)
- [Android visual themes guidance](https://developer.android.com/design/ui/mobile/guides/styles/themes)
- [Nicholas Felton: chart experiences (WWDC22)](https://developer.apple.com/videos/play/wwdc2022/110342/)
- [AccuBattery charge/discharge history](https://accubattery.zendesk.com/hc/en-us/articles/210224685-Getting-started-guide)
- [Gentler Streak activity path](https://docs.gentler.app/understanding-your-activity-path/what-is-the-activity-path)
See DESIGN.md for concrete design decisions and limitations.

## Overnight iteration: primary guidance
- [Android custom-view optimization](https://developer.android.com/develop/ui/views/layout/custom-views/optimizing-view): precompute axis and selected values rather than allocate formatted strings during chart redraw.
- [Android mobile accessibility](https://developer.android.com/design/ui/mobile/guides/foundations/accessibility): 48 dp control targets, accessible selection state and meaningful labels.
- [Nielsen Norman Group: Progressive Disclosure](https://www.nngroup.com/articles/progressive-disclosure/): source-specific notifications are a single selectable chart, with ranked sources below; app directory search comes before detailed inventory insights. Neither adds telemetry.
- [Android adaptive layouts](https://developer.android.com/design/ui/mobile/guides/layout-and-content/adapt-layout): the 320dp/150% stress case gets a separate status row, stacked detail values, call summaries without narrow columns and a readable Explore row; the normal layout stays unchanged.
- [Android FrameMetrics](https://developer.android.com/reference/android/view/FrameMetrics) and [GPU Rendering inspection](https://developer.android.com/topic/performance/rendering/inspect-gpu-rendering): host timing is not device jank or a frame-rate measurement. Validate frame timing on a device or actual guest separately.
- [Apple WWDC22: Design an effective chart](https://developer.apple.com/videos/play/wwdc2022/110340/): meaningful scale, contextual descriptions, accessible inspection. Volume history now uses discrete observed indices on the full 0..max range rather than a misleading auto-scaled smooth line.
- [Nielsen Norman Group: Dashboards, making charts easier to understand](https://www.nngroup.com/articles/dashboards-preattentive/): storage and RAM have separate at-a-glance free/available resources and their own trends; collector status is secondary.
- [Android saved UI state](https://developer.android.com/topic/libraries/architecture/views/saving-states-views), [responsive app threading](https://developer.android.com/topic/performance/threads): save only small navigation and filter state, and keep the cancelable trend reader separate from the day reader.
- [NN/g empty states](https://www.nngroup.com/articles/empty-state-interface-design/) and [error messages](https://www.nngroup.com/articles/error-message-guidelines/): distinguish loading, data unavailable, paused collection and read failure with context-specific actions; retry a read without starting collection or cloud sync.
