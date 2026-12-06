use base64::{engine::general_purpose::STANDARD, Engine as _};
use quick_xml::events::Event;
use quick_xml::Reader;
use std::collections::HashMap;
use std::fs;
use std::io::Read;
use std::path::PathBuf;
use tauri::Manager;

fn cache_dir(app: &tauri::AppHandle) -> Result<PathBuf, String> {
    let base = app
        .path()
        .app_data_dir()
        .map_err(|e| format!("Failed to resolve app_data_dir: {e}"))?;
    let dir = base.join("offline_docx");
    fs::create_dir_all(&dir).map_err(|e| format!("Failed to create cache dir: {e}"))?;
    Ok(dir)
}

fn sanitize_id(unit_id: &str) -> String {
    unit_id
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '-' || c == '_' { c } else { '_' })
        .collect()
}

#[tauri::command]
async fn download_and_cache_docx(
    app: tauri::AppHandle,
    url: String,
    unit_id: String,
) -> Result<String, String> {
    let dir = cache_dir(&app)?;
    let path = dir.join(format!("{}.docx", sanitize_id(&unit_id)));
    let resp = reqwest::get(&url)
        .await
        .map_err(|e| format!("Download failed: {e}"))?;
    if !resp.status().is_success() {
        return Err(format!("HTTP {} while downloading DOCX", resp.status()));
    }
    let bytes = resp
        .bytes()
        .await
        .map_err(|e| format!("Failed reading bytes: {e}"))?;
    fs::write(&path, &bytes).map_err(|e| format!("Failed writing cache file: {e}"))?;
    Ok(unit_id)
}

#[tauri::command]
fn list_cached_docx(app: tauri::AppHandle) -> Result<Vec<String>, String> {
    let dir = cache_dir(&app)?;
    let mut ids = Vec::new();
    for entry in fs::read_dir(&dir).map_err(|e| format!("Read dir failed: {e}"))? {
        let entry = entry.map_err(|e| e.to_string())?;
        let p = entry.path();
        if p.extension().and_then(|s| s.to_str()) == Some("docx") {
            if let Some(stem) = p.file_stem().and_then(|s| s.to_str()) {
                ids.push(stem.to_string());
            }
        }
    }
    Ok(ids)
}

#[tauri::command]
fn delete_cached_docx(app: tauri::AppHandle, unit_id: String) -> Result<(), String> {
    let dir = cache_dir(&app)?;
    let path = dir.join(format!("{}.docx", sanitize_id(&unit_id)));
    if path.exists() {
        fs::remove_file(&path).map_err(|e| format!("Failed removing cached file: {e}"))?;
    }
    Ok(())
}

fn escape_html(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
}

#[tauri::command]
fn render_docx_to_html(app: tauri::AppHandle, unit_id: String) -> Result<String, String> {
    let dir = cache_dir(&app)?;
    let path = dir.join(format!("{}.docx", sanitize_id(&unit_id)));
    if !path.exists() {
        return Err("DOCX not cached offline yet".to_string());
    }
    let file = fs::File::open(&path).map_err(|e| format!("Open failed: {e}"))?;
    let mut archive = zip::ZipArchive::new(file).map_err(|e| format!("Invalid DOCX zip: {e}"))?;

    // Load embedded images from word/media/*
    let mut media_map: HashMap<String, String> = HashMap::new();
    for i in 0..archive.len() {
        if let Ok(mut entry) = archive.by_index(i) {
            let name = entry.name().to_string();
            if name.starts_with("word/media/") {
                let mut buf = Vec::new();
                if entry.read_to_end(&mut buf).is_ok() {
                    let mime = if name.ends_with(".png") {
                        "image/png"
                    } else if name.ends_with(".jpg") || name.ends_with(".jpeg") {
                        "image/jpeg"
                    } else {
                        "application/octet-stream"
                    };
                    let b64 = STANDARD.encode(&buf);
                    media_map.insert(name, format!("data:{mime};base64,{b64}"));
                }
            }
        }
    }

    // Read word/document.xml
    let mut doc_xml = String::new();
    archive
        .by_name("word/document.xml")
        .map_err(|e| format!("Missing word/document.xml: {e}"))?
        .read_to_string(&mut doc_xml)
        .map_err(|e| format!("Failed reading document.xml: {e}"))?;

    let mut reader = Reader::from_str(&doc_xml);
    reader.config_mut().trim_text(true);

    let mut html = String::from("<article class=\"docx-reader\">");
    let mut in_p = false;
    let mut in_tbl = false;
    let mut in_tr = false;
    let mut in_tc = false;
    let mut in_omath_para = false;
    let mut in_omath = false;
    let mut p_style = String::new();
    let mut p_buf = String::new();
    let mut math_buf = String::new();

    loop {
        match reader.read_event() {
            Ok(Event::Start(ref e)) => match e.name().as_ref() {
                b"w:p" => {
                    in_p = true;
                    p_style.clear();
                    p_buf.clear();
                }
                b"m:oMathPara" if in_p => {
                    in_omath_para = true;
                }
                b"m:oMath" if in_p => {
                    in_omath = true;
                    math_buf.clear();
                }
                b"w:tbl" => {
                    in_tbl = true;
                    html.push_str("<div class=\"docx-table-wrap\"><table>");
                }
                b"w:tr" if in_tbl => {
                    in_tr = true;
                    html.push_str("<tr>");
                }
                b"w:tc" if in_tr => {
                    in_tc = true;
                    html.push_str("<td>");
                }
                _ => {}
            },
            Ok(Event::Empty(ref e)) => {
                if e.name().as_ref() == b"w:pStyle" && in_p {
                    for attr in e.attributes().flatten() {
                        if attr.key.as_ref() == b"w:val" {
                            p_style = String::from_utf8_lossy(&attr.value).to_string();
                        }
                    }
                }
            }
            Ok(Event::Text(e)) => {
                if in_p {
                    if let Ok(txt) = e.unescape() {
                        if in_omath {
                            math_buf.push_str(&escape_html(&txt));
                        } else {
                            p_buf.push_str(&escape_html(&txt));
                        }
                    }
                }
            }
            Ok(Event::End(ref e)) => match e.name().as_ref() {
                b"m:oMath" if in_omath => {
                    if !math_buf.trim().is_empty() {
                        if in_omath_para {
                            p_buf.push_str(&format!("<div class=\"docx-math-display\">$${}$$</div>", math_buf.trim()));
                        } else {
                            p_buf.push_str(&format!("<span class=\"docx-math\">${}$</span>", math_buf.trim()));
                        }
                    }
                    in_omath = false;
                }
                b"m:oMathPara" => {
                    in_omath_para = false;
                }
                b"w:p" => {
                    if !p_buf.trim().is_empty() {
                        let tag = if p_style.contains("Heading1") || p_style == "Title" {
                            "h1"
                        } else if p_style.contains("Heading2") {
                            "h2"
                        } else if p_style.contains("Heading3") {
                            "h3"
                        } else {
                            "p"
                        };
                        html.push_str(&format!("<{tag}>{p_buf}</{tag}>"));
                    }
                    in_p = false;
                }
                b"w:tc" if in_tc => {
                    html.push_str("</td>");
                    in_tc = false;
                }
                b"w:tr" if in_tr => {
                    html.push_str("</tr>");
                    in_tr = false;
                }
                b"w:tbl" if in_tbl => {
                    html.push_str("</table></div>");
                    in_tbl = false;
                }
                _ => {}
            },
            Ok(Event::Eof) => break,
            Err(e) => return Err(format!("XML parse error: {e}")),
            _ => {}
        }
    }

    if !media_map.is_empty() {
        html.push_str("<div class=\"docx-figures\"><h3>Embedded Figures</h3>");
        for (_name, data_uri) in media_map {
            html.push_str(&format!("<img src=\"{data_uri}\" class=\"docx-fig-img\" />"));
        }
        html.push_str("</div>");
    }

    html.push_str("</article>");
    Ok(html)
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .invoke_handler(tauri::generate_handler![
            download_and_cache_docx,
            list_cached_docx,
            delete_cached_docx,
            render_docx_to_html
        ])
        .run(tauri::generate_context!())
        .expect("error while running tauri application");
}
