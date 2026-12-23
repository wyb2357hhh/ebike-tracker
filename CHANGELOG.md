# Changelog

All notable changes to this project are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses semantic versioning.

## [Unreleased]

### Added

- Open-source repository documentation, privacy notes, security policy, CI and contribution templates.

### Fixed

- Guard foreground notification updates when `POST_NOTIFICATIONS` is denied.
- Support non-portrait screens and modern adaptive launcher icons.
- Disable Android backup explicitly on both legacy and Android 12+ devices.

## [0.2.1] - 2026-12-23

### Added

- Background GPS ride recording with a foreground location service.
- Local Room storage for rides, samples, corners and corner groups.
- Automatic corner detection, manual corner marking and per-corner metrics.
- Corner and ride scoring with plain-language suggestions.
- Repeated-corner grouping and historical comparison.
- Speed-coloured track rendering with optional AMap base map.
- Diagnostic ZIP export containing summaries, CSV samples and event logs.