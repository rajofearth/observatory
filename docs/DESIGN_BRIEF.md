# Observatory design brief — independent exploration

Read [PRODUCT_VISION.md](PRODUCT_VISION.md) first. The earlier `docs/design/` screens were an exploratory concept, not an approved visual direction. Do not inherit their layout, sidebar, tabs, palette, typography or other design decisions. Work from functional requirements and the actual data, not generic analytics dashboard conventions.

## Product

A native Windows personal intelligence command center for one person across multiple enrolled devices, rather than a collection of screen-time, Task Manager, maps, finance, audio and file-management dashboards. Useful even without AI; an optional authorized intelligence client can correlate events, query evidence, subscribe to meaningful changes and request device actions.

## The design challenge

Organize the following capabilities into coherent workflows. Decide composition, navigation, visual language, interaction model and information hierarchy independently.

- Live/last-known device health and connectivity: battery, charging, temperature, storage, CPU/GPU/network, peripherals, data coverage, synchronization and transfers.
- Windows Task Manager-like current and historical per-process/app CPU/RAM/GPU/disk/network, process identity, utilization spikes, windows, foreground/idle/lock intervals, website/browser activity, installed/unused apps, and development/build/game/media context.
- Android usage/unlocks/screen state, device sensors, GPS routes/visits, steps/movement, call metadata, meaningful notification events, volume/playback, power/hardware and connectivity.
- Real automatically available maps, routes, visits, timestamps, location accuracy, movement and recurring/deviating journeys. Offline fallback, date/range selection, zoom and route inspection.
- Spending from authorized transaction records and notifications: amounts, merchants/categories, timestamps, totals, recurring expenses, budget impact, duplicates and corrections.
- Media sessions and playback history, available title/artist/channel, app, output device, elapsed time and relation to work.
- Journal/audio: capture sessions, timestamps, audio playback/waveform, time-coded transcript, lecture notes/decisions/commitments, search and jump to evidence; transfer/transcription progress.
- Phone media/gallery and permitted filesystem browsing from Windows: folder navigation, thumbnails, viewing/streaming, file organization, reversible trash, bidirectional sharing and verified transfer queue.
- A person-level chronological context across those sources, comparison, overlapping activity, gaps and evidence inspection. The user should see relationships, e.g. time at a place linked to a discussion, a different journey, or an expense; a resource spike linked to a development activity.
- Intelligence: evidence-based answers and hypotheses, relevant alerts, event subscriptions, bring-your-own model/agent, status and history of authorized actions, actual native phone alarms/timers and future device capabilities.

Design for the most useful questions: what did I do, why was today different, what consumed resources, where was I, what did I spend or learn, what requires attention, and how can I act? Support details on demand, real timestamps/source provenance, known/unknown coverage, meaningful comparisons, seek/search and usable views of large histories. Treat illustrative data as illustrative.

All actual capabilities should have a home; no requirement to use a predefined sidebar, tabs, card grid or specific style. No design-only fake metrics. Native Windows 11 conventions, legibility, system theme, adaptive sizes, keyboard/high-DPI access and responsiveness matter. Native app implementation: no WebView2, Electron or NodeJS. Android has its own native, efficient mobile interactions.

Use reference-led visual audit and interaction craft, selectively applying [Batu's design skills](https://github.com/batuhankarasakal/Skills) and [Unslop by Damir Sokolovsky](https://github.com/heydamir/unslop) as guidance (not runtime dependencies). Quiet chrome and one meaningful content focal point; do not mechanically apply any preselected layouts. Preserve useful interactions and functional states, including empty, offline, stale, unavailable, denied, loading, transfer failures and completion. Test actual rendered behavior before marking a UI shipped.

This brief is suitable to give any design agent. Be creative; the owner will choose the visual direction.
