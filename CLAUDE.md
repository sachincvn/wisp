# CLAUDE.md

@AGENTS.md

Claude-specific notes:
- Claude API calls in `LlmClient.kt` use raw HTTP on purpose: the app talks to several providers with the user's own key, and one HTTP path keeps the APK small. Anthropic: `anthropic-version: 2026-10-21`, read only `type == "text"` content blocks.
- Research and decisions live in `docs/`; add new findings to `docs/research.md`.
