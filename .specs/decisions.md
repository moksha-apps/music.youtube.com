# Decisions

Record the date, choice, alternative, reason and consequence for each decision.

## 2026-12-27 · Playback and proof

New documents block playback until a deliberate site gesture or a native request for the active item in the verified document. A native start requires the same account scope in both contexts. Cancel the request when leaving. Keep the existing 4.5 second account deadline during navigation. Waiting for the first private player row has its own deadline after matching proof. Do not extend the account deadline to hide a slow reload. Reuse the freshly observed document key within a single navigation and avoid an immediate duplicate proof read. A missing row cannot enable transport.
