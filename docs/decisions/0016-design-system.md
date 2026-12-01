# 0016. Design system: warm editorial theme adapted from the "claude" DESIGN.md analysis

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
The UI is a history timeline with long reading in the detail pane; ruler cards must stand out from
figure cards. Templates considered: `claude` (warm cream, serif, editorial), `wired` (stark magazine
black/white, only 9 colors), `aljazeera` (news, timeline dots, single orange accent).

## Decision
Use `claude` from VoltAgent/awesome-design-md@fcc70284932276d085f01ef9f83edde90b1258cb
(`design-md/claude/DESIGN.md`, MIT), customized in `DESIGN.md` § "Customizations for ChatToExplore":
- Fonts replaced by open fonts with full Vietnamese support: Noto Serif (display, names), Be Vietnam Pro (UI).
- Primary changed from the source coral to lacquer red `#8c2f23`.
- New tokens: `ruler-band`, `ruler-surface`, `ruler-gold` (decorative only), `legendary-surface`,
  `legendary-ink`, `muted-on-card`.
- Light theme only in v1. All text pairs checked ≥ 4.5:1.
- No brand assets (marks, names, illustrations, proprietary fonts) from the source.

## Rejected
- `wired`: too few colors for the ruler/figure distinction; would need a custom palette anyway.
- `aljazeera`: breaking-news tone does not fit a history reference.

## Consequences
- All colors and sizes come from one token file (`services/web/src/main/webapp/static/css/tokens.css`); no hardcoded values elsewhere.
- Revisit when: a dark theme is requested.
