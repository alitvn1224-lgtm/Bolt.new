# Rahgozar UI preview — AI handoff

## What this is
A standalone, editable HTML/CSS/JavaScript preview of the Rahgozar Android VPN home screen. The source of truth for this preview is `docs/rahgozar-ui-preview/index.html`.

## Preview
- Open the HTML file directly in any modern browser.
- Hosted source: https://github.com/alitvn1224-lgtm/Bolt.new/blob/feat/adaptive-censorship-resilience/docs/rahgozar-ui-preview/index.html
- Raw source: https://raw.githubusercontent.com/alitvn1224-lgtm/Bolt.new/feat/adaptive-censorship-resilience/docs/rahgozar-ui-preview/index.html
- Browser-rendered preview (third-party HTML Preview): https://htmlpreview.github.io/?https://raw.githubusercontent.com/alitvn1224-lgtm/Bolt.new/feat/adaptive-censorship-resilience/docs/rahgozar-ui-preview/index.html

## Editing with another AI
Give the AI this repository URL and ask it to edit `docs/rahgozar-ui-preview/index.html` directly. It is a single self-contained file: styles and interactions are embedded; no build tools, package manager, external libraries, or assets are required. Ask the AI to return the complete updated HTML file or commit its changes to a separate branch so the result can be reviewed.

Suggested prompt:

> Read `docs/rahgozar-ui-preview/index.html` and improve the Rahgozar home-screen UI. Keep it a standalone responsive HTML file, preserve Persian RTL layout, keep the central animated orb and the five action buttons arranged as two buttons per row plus one centered button on the last row. Maintain the near-black upper background, dark green/teal lower gradient, subtle green glow near the bottom, and one faint large ring on the right. Do not introduce bright corner lights or stack all five buttons vertically. Make only the requested UI changes, keep the code readable, and explain every changed section. Do not touch Android source files, workflow files, APKs, or the protected files listed below.

## Design constraints / protected files
- Preserve the approved composition: near-black upper region; dark green/teal lower gradient; soft green glow near the bottom; one faint large ring on the right.
- Keep the central orb and its orbit rings.
- Keep five controls in a 2 + 2 + 1 centered layout.
- Do not add bright corner glows or change the overall color mood without explicit approval.
- Do not edit `MainActivity(1).kt` or `rahgozar-android-ui-redesign.zip`. Those are explicitly protected by the project owner.
- This folder is a design preview only. Its button interactions are illustrative; they do not establish a VPN tunnel, scan servers, or measure real network speed.

## Validation checklist
1. Open `index.html` in Chrome on desktop and Android.
2. Check RTL text, no horizontal overflow, and the five-button layout.
3. Check orb click/keyboard activation and the demo toast messages.
4. Confirm no external assets or runtime dependencies were added.
5. Review the diff and leave protected files untouched.
