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
