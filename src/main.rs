use eframe::egui;
use std::fs;
use std::sync::{Arc, Mutex};

fn main() -> eframe::Result<()> {
    let crash_log: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));
    let hook_log = Arc::clone(&crash_log);

    std::panic::set_hook(Box::new(move |info| {
        let msg = format!("PANIC: {info}");
        let _ = fs::write("crash.log", &msg);
        if let Ok(mut slot) = hook_log.lock() {
            *slot = Some(msg);
        }
    }));

    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_inner_size([480.0, 320.0])
            .with_title("MyLinuxRust"),
        ..Default::default()
    };

    eframe::run_native(
        "MyLinuxRust",
        options,
        Box::new(move |_cc| Ok(Box::new(MyApp { count: 0, crash_log }))),
    )
}

struct MyApp {
    count: i32,
    crash_log: Arc<Mutex<Option<String>>>,
}

impl eframe::App for MyApp {
    fn update(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        let err_msg = self.crash_log.lock().ok().and_then(|s| s.clone());

        egui::CentralPanel::default().show(ctx, |ui| {
            if let Some(msg) = err_msg {
                ui.heading(egui::RichText::new("Error Log").color(egui::Color32::from_rgb(244, 112, 103)));
                ui.add_space(8.0);
                egui::ScrollArea::vertical().max_height(180.0).show(ui, |ui| {
                    ui.monospace(&msg);
                });
                ui.add_space(10.0);
                if ui.button("Salin Error").clicked() {
                    ctx.copy_text(msg);
                }
                return;
            }

            ui.vertical_centered(|ui| {
                ui.add_space(40.0);
                ui.heading("Halo dari Rust GUI (eframe)!");
                ui.add_space(12.0);
                ui.label(format!("Hitungan: {}", self.count));
                ui.add_space(16.0);
                if ui.button("Tambah").clicked() {
                    self.count += 1;
                }
            });
        });
    }
}
