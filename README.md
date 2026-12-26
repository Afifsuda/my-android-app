# Cctvrumah — Linux

A native Linux desktop shell built with **Rust + GTK3 + WebKitGTK 4.1**.

## Requirements (Linux Mint 22.x / Ubuntu 24.04)

Build dependencies:

```bash
sudo apt update
sudo apt install build-essential pkg-config libgtk-3-dev libwebkit2gtk-4.1-dev
```

Install Rust with rustup, then run from the project root:

```bash
cargo run
```

## Build release

```bash
cargo build --release
```

The executable is `target/release/cctvrumah`. Keep the `web/` directory beside the executable, or set `CCTVRUMAH_WEB_DIR` to the directory containing `index.html`.

The GitHub Actions workflow creates `Cctvrumah-linux-x86_64.tar.gz`. Extract it and run:

```bash
tar -xzf Cctvrumah-linux-x86_64.tar.gz
cd Cctvrumah-linux-x86_64
./cctvrumah
```

The target machine needs the GTK3 and WebKitGTK 4.1 runtime libraries installed.

## Architecture

- `src/main.rs`: GTK3 desktop window and WebKitGTK host.
- `src/bridge.rs`: JavaScript bridge bootstrap for Linux-native integrations.
- `web/`: frontend assets (HTML, CSS, JavaScript).
- `.github/workflows/build-linux.yml`: Linux x86_64 build implementation.
- `.github/workflows/build-apk.yml`: compatibility entry point for the IDE build action; delegates to the Linux workflow.

There are no Android Gradle modules, Android WebView host, or APK build steps in this project.
