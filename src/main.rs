mod ui_engine;

use gio::prelude::*;
use gtk::prelude::*;

fn main() {
    let app = gtk::Application::new(
        Some("com.cctvapp.cctvrumah"),
        gio::ApplicationFlags::FLAGS_NONE,
    );

    app.connect_activate(|app| {
        let window = gtk::ApplicationWindow::new(app);
        window.set_title("Cctvrumah — Native Rust");
        window.set_default_size(1280, 800);
        window.set_position(gtk::WindowPosition::Center);

        match ui_engine::load_ui() {
            Ok(root) => {
                let scroll = gtk::ScrolledWindow::new(
                    None::<&gtk::Adjustment>,
                    None::<&gtk::Adjustment>,
                );
                scroll.set_policy(gtk::PolicyType::Automatic, gtk::PolicyType::Automatic);
                scroll.add(&root);
                window.add(&scroll);
            }
            Err(error) => {
                let message = gtk::Label::new(Some(&format!(
                    "Gagal memuat UI native Cctvrumah:\n{}",
                    error
                )));
                message.set_line_wrap(true);
                message.set_margin_top(32);
                message.set_margin_start(32);
                message.set_margin_end(32);
                window.add(&message);
            }
        }

        window.show_all();
    });

    app.run();
}
