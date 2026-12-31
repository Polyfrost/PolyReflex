# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- Added support for Minecraft 26.1 and 26.1.1

### Changed

- Fabric Language Kotlin is now required
- Raised the minimum Fabric Loader version to 0.19.5, or 0.20.1 on Minecraft 26.4
- Each build now declares the Minecraft versions it supports, so Fabric Loader shows an error on other versions instead of the game crashing

### Fixed

- Fixed Polydium's present thread staying off when PolyReflex is turned off with `-Dpolyreflex.off=true`
- Fixed Minecraft's FPS limiter running on top of the NVIDIA Reflex or AMD Anti-Lag 2 limit on Minecraft 1.21.11
- Fixed the FPS limit not applying when the NVIDIA driver rejects the Reflex settings
- Fixed the FPS limit not applying on the "Saving world" screen with NVIDIA Reflex or AMD Anti-Lag 2 on Minecraft 26.1 and newer

## [0.2.4] - 2026-12-12

### Added

- Added support for Minecraft 26.4

### Fixed

- Fixed a large FPS loss on GPUs without NVIDIA Reflex or AMD Anti-Lag 2 support when VSync is off

## [0.2.3] - 2026-12-06

### Changed

- Raised the minimum supported Polydium version to 1.4.33

### Fixed

- Fixed a crash with Polydium's Vulkan backend on 1.21.11 and 26.1

## [0.2.2] - 2026-12-05

### Changed

- Marked as incompatible with the Reflex Anti-Lag mod, since it has overlapping functionality

## [0.2.1] - 2026-11-16

### Added

- Added 1.21.11 and 26.1.2 support (requires Polydium)

## [0.2.0] - 2026-11-07

### Added

- Added NVIDIA Reflex and AMD Anti-Lag 2 input latency reduction for Minecraft's Vulkan backend on 26.2 and 26.3
- Added a software fallback that reduces input latency on GPUs without NVIDIA Reflex or AMD Anti-Lag 2
- Added frame rate limiting through NVIDIA Reflex or AMD Anti-Lag 2 in place of the game's own limiter
