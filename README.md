# Cctvrumah — Native Rust Linux

Cctvrumah is a native Linux desktop application. Its UI source is authored as HTML + CSS, parsed and translated into native GTK widgets by Rust. Application behavior and event handling are Rust-only.

## Runtime architecture

- Rust owns the application, state, event handlers, UI tree and rendering integration.
- `scraper` parses HTML using the Rust html5ever stack.
- The Rust UI engine maps supported HTML elements to native GTK3 widgets.
- CSS rules are parsed in Rust and the supported visual declarations are translated to GTK CSS.
- GTK3 renders the native widget tree using its Cairo-based rendering stack.
- No WebKitGTK, Chromium, browser process, JavaScript engine, Node.js or JavaScript application code is used.

This is an initial native UI engine, not a full standards-compliant browser. The current implementation supports common structural tags, labels, buttons, simple class/id/tag selectors, and common visual CSS properties. Flex/grid layout and the wider CSS specification are not yet fully implemented.

## Requirements (Linux Mint 22.x / Ubuntu 24.04)

```bash
sudo apt update
sudo apt install build-essential pkg-config libgtk-3-dev
```

Install Rust with rustup, then run:

```bash
cargo run
cargo build --release
```

The executable is `target/release/cctvrumah`. Keep the `web/` directory beside the executable, or set `CCTVRUMAH_WEB_DIR` to its path.

## Project structure

- `src/main.rs`: GTK3 native desktop window.
- `src/ui_engine.rs`: Rust HTML/CSS parsing, widget construction, style translation and native event handlers.
- `web/index.html`: UI structure.
- `web/styles.css`: supported style rules.
- `.github/workflows/build-linux.yml`: Linux x86_64 build and GitHub Release workflow.
- `.github/workflows/build-apk.yml`: IDE compatibility entry point delegating to the Linux workflow.
