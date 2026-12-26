use gtk::prelude::*;
use scraper::{ElementRef, Html, Node, Selector};
use std::cell::RefCell;
use std::env;
use std::fs;
use std::path::PathBuf;
use std::rc::Rc;

#[derive(Clone)]
struct CssRule {
    selector: String,
    declarations: Vec<(String, String)>,
}

#[derive(Default)]
struct Bindings {
    status: RefCell<Option<gtk::Label>>,
    status_pill: RefCell<Option<gtk::Label>>,
    device_info: RefCell<Option<gtk::Label>>,
}

pub fn load_ui() -> Result<gtk::Widget, String> {
    let web_dir = find_web_dir().ok_or_else(|| {
        "Folder web/ tidak ditemukan di direktori kerja atau di sebelah executable.".to_string()
    })?;
    let html = fs::read_to_string(web_dir.join("index.html"))
        .map_err(|error| format!("Tidak bisa membaca index.html: {error}"))?;
    let css = fs::read_to_string(web_dir.join("styles.css"))
        .unwrap_or_else(|_| String::new());

    let document = Html::parse_document(&html);
    let body_selector = Selector::parse("body").map_err(|error| error.to_string())?;
    let body = document
        .select(&body_selector)
        .next()
        .ok_or_else(|| "Elemen <body> tidak ditemukan.".to_string())?;

    let rules = parse_stylesheet(&css);
    let bindings = Rc::new(Bindings::default());
    let provider = gtk::CssProvider::new();
    let mut generated_css = String::new();
    let mut next_id = 0usize;

    let root = render_element(
        body,
        &rules,
        &bindings,
        &mut generated_css,
        &mut next_id,
    );

    if !generated_css.is_empty() {
        if let Err(error) = provider.load_from_data(generated_css.as_bytes()) {
            eprintln!("[Cctvrumah] CSS GTK tidak sepenuhnya dapat diterapkan: {error}");
        } else if let Some(screen) = gtk::gdk::Screen::default() {
            gtk::StyleContext::add_provider_for_screen(
                &screen,
                &provider,
                gtk::STYLE_PROVIDER_PRIORITY_APPLICATION,
            );
        }
    }

    Ok(root)
}

fn render_element(
    element: ElementRef<'_>,
    rules: &[CssRule],
    bindings: &Rc<Bindings>,
    generated_css: &mut String,
    next_id: &mut usize,
) -> gtk::Widget {
    let tag = element.value().name().to_ascii_lowercase();
    let id = element.attr("id").unwrap_or("").to_string();
    let classes: Vec<String> = element
        .attr("class")
        .unwrap_or("")
        .split_whitespace()
        .map(str::to_string)
        .collect();

    let computed = compute_style(&tag, &id, &classes, rules);
    let current_id = *next_id;
    *next_id += 1;
    let unique_class = format!("cctv-node-{current_id}");

    let widget: gtk::Widget = if tag == "button" {
        let text = element.text().collect::<String>().trim().to_string();
        let button = gtk::Button::with_label(&text);
        wire_button(&button, &id, bindings);
        button.upcast()
    } else if is_text_tag(&tag) {
        let text = element.text().collect::<String>().trim().to_string();
        let label = gtk::Label::new(Some(&text));
        label.set_xalign(0.0);
        label.set_line_wrap(true);
        label.set_selectable(tag == "pre");
        register_label(&label, &id, bindings);
        label.upcast()
    } else {
        let is_inline = tag == "span" && element.children().all(|child| {
            matches!(child.value(), Node::Text(text) if !text.trim().is_empty())
        });
        if is_inline {
            let text = element.text().collect::<String>().trim().to_string();
            let label = gtk::Label::new(Some(&text));
            label.set_xalign(0.0);
            label.set_line_wrap(true);
            register_label(&label, &id, bindings);
            label.upcast()
        } else {
            let horizontal = computed
                .iter()
                .any(|(key, value)| key == "display" && (value == "flex" || value == "inline-flex"))
                && !computed.iter().any(|(key, value)| key == "flex-direction" && value == "column");
            let spacing = computed
                .iter()
                .find(|(key, _)| key == "gap")
                .and_then(|(_, value)| value.trim_end_matches("px").parse::<i32>().ok())
                .unwrap_or(8)
                .clamp(0, 64);
            let container = gtk::Box::new(
                if horizontal { gtk::Orientation::Horizontal } else { gtk::Orientation::Vertical },
                spacing,
            );
            container.set_hexpand(true);

            for child in element.children() {
                match child.value() {
                    Node::Element(_) => {
                        if let Some(child_element) = ElementRef::wrap(child) {
                            let child_tag = child_element.value().name();
                            if matches!(child_tag, "head" | "script" | "style" | "meta" | "link" | "title") {
                                continue;
                            }
                            let child_widget = render_element(
                                child_element,
                                rules,
                                bindings,
                                generated_css,
                                next_id,
                            );
                            container.pack_start(&child_widget, false, false, 0);
                        }
                    }
                    Node::Text(text) => {
                        let value = text.trim();
                        if !value.is_empty() {
                            let label = gtk::Label::new(Some(value));
                            label.set_xalign(0.0);
                            label.set_line_wrap(true);
                            container.pack_start(&label, false, false, 0);
                        }
                    }
                    _ => {}
                }
            }
            container.upcast()
        }
    };

    widget.set_widget_name(if id.is_empty() { &tag } else { &id });
    widget.style_context().add_class(&unique_class);
    widget.style_context().add_class(&format!("html-{tag}"));
    for class in &classes {
        widget.style_context().add_class(class);
    }

    let declarations = to_gtk_declarations(&computed);
    if !declarations.is_empty() {
        generated_css.push_str(&format!(".{unique_class} {{ {declarations} }}\n"));
    }

    if element.attr("hidden").is_some() || id == "device-info" {
        widget.set_no_show_all(true);
        widget.hide();
    }

    widget
}

fn is_text_tag(tag: &str) -> bool {
    matches!(
        tag,
        "h1" | "h2" | "h3" | "h4" | "h5" | "h6" | "p" | "pre" | "small" | "strong" | "em" | "code"
    )
}

fn register_label(label: &gtk::Label, id: &str, bindings: &Rc<Bindings>) {
    match id {
        "status" => *bindings.status.borrow_mut() = Some(label.clone()),
        "status-pill" => *bindings.status_pill.borrow_mut() = Some(label.clone()),
        "device-info" => *bindings.device_info.borrow_mut() = Some(label.clone()),
        _ => {}
    }
}

fn wire_button(button: &gtk::Button, id: &str, bindings: &Rc<Bindings>) {
    match id {
        "check-btn" => {
            let bindings = Rc::clone(bindings);
            button.connect_clicked(move |_| {
                if let Some(status) = bindings.status.borrow().as_ref() {
                    status.set_text("Native Rust UI Engine aktif. HTML dan CSS dirender menjadi widget GTK; tidak ada browser engine atau JavaScript runtime.");
                }
                if let Some(pill) = bindings.status_pill.borrow().as_ref() {
                    pill.set_text("Rust native");
                }
            });
        }
        "info-btn" => {
            let bindings = Rc::clone(bindings);
            button.connect_clicked(move |_| {
                let details = format!(
                    "Runtime: Cctvrumah Rust Native UI\nOS: {}\nArsitektur: {}\nExecutable: {}\nRenderer: GTK3 / Cairo\nHTML parser: html5ever via scraper\nJavaScript: tidak digunakan",
                    env::consts::OS,
                    env::consts::ARCH,
                    env::current_exe()
                        .map(|path| path.display().to_string())
                        .unwrap_or_else(|_| "tidak diketahui".to_string())
                );
                if let Some(info) = bindings.device_info.borrow().as_ref() {
                    info.set_text(&details);
                    info.show();
                }
                if let Some(status) = bindings.status.borrow().as_ref() {
                    status.set_text("Informasi runtime native berhasil dibaca oleh Rust.");
                }
                if let Some(pill) = bindings.status_pill.borrow().as_ref() {
                    pill.set_text("Info native");
                }
            });
        }
        _ => {}
    }
}

fn parse_stylesheet(css: &str) -> Vec<CssRule> {
    let clean = css.replace("/*", "\u{0}").replace("*/", "\u{0}");
    let clean = clean
        .split('\u{0}')
        .enumerate()
        .filter_map(|(index, part)| if index % 2 == 0 { Some(part) } else { None })
        .fold(String::new(), |mut output, part| {
            output.push_str(part);
            output
        });

    let mut rules = Vec::new();
    let mut cursor = 0usize;
    while cursor < clean.len() {
        let Some(relative_open) = clean[cursor..].find('{') else { break };
        let open = cursor + relative_open;
        let selector = clean[cursor..open].trim().to_string();
        let mut depth = 1usize;
        let mut end = open + 1;
        for (offset, ch) in clean[open + 1..].char_indices() {
            match ch {
                '{' => depth += 1,
                '}' => {
                    depth -= 1;
                    if depth == 0 {
                        end = open + 1 + offset;
                        break;
                    }
                }
                _ => {}
            }
        }
        if depth != 0 { break; }
        let body = &clean[open + 1..end];
        cursor = end + 1;

        if selector.starts_with('@') || selector.is_empty() {
            continue;
        }

        let declarations: Vec<(String, String)> = body
            .split(';')
            .filter_map(|entry| {
                let (key, value) = entry.split_once(':')?;
                let key = key.trim().to_ascii_lowercase();
                let value = value.trim().trim_end_matches('!').trim().to_string();
                (!key.is_empty() && !value.is_empty()).then_some((key, value))
            })
            .collect();

        for selector_part in selector.split(',').map(str::trim).filter(|s| !s.is_empty()) {
            rules.push(CssRule {
                selector: selector_part.to_string(),
                declarations: declarations.clone(),
            });
        }
    }
    rules
}

fn compute_style(tag: &str, id: &str, classes: &[String], rules: &[CssRule]) -> Vec<(String, String)> {
    let mut result: Vec<(String, String)> = Vec::new();
    for rule in rules {
        if selector_matches(&rule.selector, tag, id, classes) {
            for (key, value) in &rule.declarations {
                if let Some(existing) = result
                    .iter_mut()
                    .find(|entry| entry.0.as_str() == key.as_str())
                {
                    existing.1 = value.clone();
                } else {
                    result.push((key.clone(), value.clone()));
                }
            }
        }
    }
    result
}

fn selector_matches(selector: &str, tag: &str, id: &str, classes: &[String]) -> bool {
    if selector == "*" || selector == ":root" {
        return false;
    }
    let simple = selector
        .split_whitespace()
        .last()
        .unwrap_or(selector)
        .split(':')
        .next()
        .unwrap_or("")
        .trim();
    if simple.is_empty() || simple.starts_with('@') {
        return false;
    }

    let mut token = String::new();
    let mut mode = 't';
    let mut tokens = Vec::new();
    for ch in simple.chars() {
        if ch == '.' || ch == '#' {
            if !token.is_empty() {
                tokens.push((mode, token.clone()));
                token.clear();
            }
            mode = ch;
        } else {
            token.push(ch);
        }
    }
    if !token.is_empty() {
        tokens.push((mode, token));
    }

    tokens.into_iter().all(|(kind, value)| match kind {
        't' => value == tag || value == "*",
        '.' => classes.iter().any(|class| class == &value),
        '#' => id == value.as_str(),
        _ => false,
    })
}

fn to_gtk_declarations(style: &[(String, String)]) -> String {
    let mut output = Vec::new();
    for (key, value) in style {
        let safe = match key.as_str() {
            "color" | "font-size" | "font-weight" | "font-family" | "border-radius"
            | "padding" | "min-height" | "min-width"
            | "opacity" | "text-align" | "border" | "border-color" | "border-width"
            | "border-style" | "background-color" => Some(value.as_str()),
            "background" => extract_color(value),
            _ => None,
        };
        if let Some(value) = safe {
            if value.contains("url(") || value.contains("var(") || value.contains("gradient(") {
                continue;
            }
            output.push(format!("{key}: {value};"));
        }
    }
    output.join(" ")
}

fn extract_color(value: &str) -> Option<&str> {
    let start = value.find('#')?;
    let tail = &value[start..];
    let len = tail[1..]
        .chars()
        .take_while(|ch| ch.is_ascii_hexdigit())
        .count()
        + 1;
    (len == 4 || len == 7 || len == 9).then_some(&tail[..len])
}

fn find_web_dir() -> Option<PathBuf> {
    if let Ok(path) = env::var("CCTVRUMAH_WEB_DIR") {
        let candidate = PathBuf::from(path);
        if candidate.join("index.html").is_file() {
            return Some(candidate);
        }
    }

    if let Ok(cwd) = env::current_dir() {
        let candidate = cwd.join("web");
        if candidate.join("index.html").is_file() {
            return Some(candidate);
        }
    }

    let candidate = env::current_exe()
        .ok()?
        .parent()?
        .join("web");
    candidate.join("index.html").is_file().then_some(candidate)
}
