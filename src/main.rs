mod bridge;

use gio::prelude::*;
use gtk::prelude::*;
use std::env;
use std::path::PathBuf;
use webkit2gtk::prelude::*;
use webkit2gtk::{LoadEvent, SettingsExt, WebView, WebViewExt};

fn main() {
    let app = gtk::Application::new(
        Some("com.cctvapp.cctvrumah"),
        gio::ApplicationFlags::FLAGS_NONE,
    );

    app.connect_activate(|app| {
        let window = gtk::ApplicationWindow::new(app);
        window.set_title("Cctvrumah — Linux");
        window.set_default_size(1280, 800);
        window.set_position(gtk::WindowPosition::Center);

        let webview = WebView::new();

        if let Some(settings) = webview.settings() {
            settings.set_enable_javascript(true);
            settings.set_enable_developer_extras(false);
        }

        let injected_bridge = bridge::INJECTED_BRIDGE.to_string();
        webview.connect_load_changed(move |view, event| {
            if event == LoadEvent::Finished {
                view.run_javascript(
                    &injected_bridge,
                    None::<&gio::Cancellable>,
                    |_| {},
                );
            }
        });

        if let Some(index) = find_web_index() {
            let uri = gio::File::for_path(index).uri();
            webview.load_uri(uri.as_str());
        } else {
            eprintln!("Tidak menemukan web/index.html. Jalankan aplikasi dari folder proyek atau letakkan folder web di sebelah executable.");
            webview.load_html(
                "<!doctype html><meta charset='utf-8'><title>Cctvrumah</title><body style='background:#111827;color:#e5e7eb;font:16px sans-serif;padding:32px'><h1>Folder web tidak ditemukan</h1><p>Pastikan folder <code>web/</code> berada di sebelah executable Cctvrumah.</p></body>",
                None,
            );
        }

        window.add(&webview);
        window.show_all();
    });

    app.run();
}

fn find_web_index() -> Option<PathBuf> {
    if let Ok(path) = env::var("CCTVRUMAH_WEB_DIR") {
        let candidate = PathBuf::from(path).join("index.html");
        if candidate.is_file() {
            return Some(candidate);
        }
    }

    let cwd_candidate = env::current_dir().ok()?.join("web").join("index.html");
    if cwd_candidate.is_file() {
        return Some(cwd_candidate);
    }

    let executable_candidate = env::current_exe()
        .ok()?
        .parent()?
        .join("web")
        .join("index.html");

    executable_candidate.is_file().then_some(executable_candidate)
}
