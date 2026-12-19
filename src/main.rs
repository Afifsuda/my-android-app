use std::fs;
use tao::{
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoop},
    window::WindowBuilder,
};
use wry::WebViewBuilder;

fn main() -> wry::Result<()> {
    std::panic::set_hook(Box::new(|info| {
        let _ = fs::write("crash.log", format!("PANIC: {info}"));
    }));

    let event_loop = EventLoop::new();
    let window = WindowBuilder::new()
        .with_title("MyLinuxWeb")
        .build(&event_loop)
        .unwrap();

    let raw_html = include_str!("../assets/www/index.html");
    let css = include_str!("../assets/www/styles.css");
    let js = include_str!("../assets/www/app.js");

    // Inline CSS & JS agar pasti jalan saat dimuat lewat with_html()
    let html = raw_html
        .replace(
            "<link rel=\"stylesheet\" href=\"styles.css\" />",
            &format!("<style>\n{css}\n</style>"),
        )
        .replace(
            "<script src=\"app.js\"></script>",
            &format!("<script>\n{js}\n</script>"),
        );

    let _webview = WebViewBuilder::new()
        .with_html(html)
        .build(&window)?;

    event_loop.run(move |event, _, control_flow| {
        *control_flow = ControlFlow::Wait;
        if let Event::WindowEvent { event: WindowEvent::CloseRequested, .. } = event {
            *control_flow = ControlFlow::Exit;
        }
    });
}
