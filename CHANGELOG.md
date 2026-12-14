# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project uses versions of the form `<mod version>-<dev|release>` produced by
`./gradlew build -DisDev=<true|false>`.

## [Unreleased]

### Changed

- Shared GameTest suites and client integration checks compile in `src/gametest`
  during `check`. Development runs and the GameTest server load this source set.
  The release JAR contains only the runtime code and assets.
- JVM tests reuse GameTest fixtures. The precision editor's compatibility tests
  read their versioned inputs from `src/test/resources`.

## [0.0.4-alpha] - 2026-10-18

### Added

- First changelog entry for the Minecraft 26.2 / NeoForge 26.2 line.
