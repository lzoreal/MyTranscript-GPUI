#![allow(clippy::print_stdout)] // 命令行诊断工具：stdout 就是它唯一的输出通道
// 冒烟：直接调 sharecard::render 落一张样张，验证 System.Drawing 管线可用。
// 用法：`cargo run --bin sharesmoke [share|quote] [输出目录]`（默认 share，落到「下载」）。
fn main() {
    let kind = match std::env::args().nth(1).as_deref() {
        Some("quote") => mytranscript::sharecard::Kind::Quote,
        _ => mytranscript::sharecard::Kind::Share,
    };
    let card = mytranscript::sharecard::Card {
        kind,
        show: "The Rest Is History",
        title: "723. The Charge of the Light Brigade",
        en: "And so they had a very high opinion of him, which is why the whole thing collapsed.",
        zh: "所以他们对他的评价很高，这也是整件事崩掉的原因。",
        time: "00:08:13",
        stem: if kind == mytranscript::sharecard::Kind::Quote {
            "quote-smoke".into()
        } else {
            "cue-smoke".into()
        },
    };
    let r = match std::env::args().nth(2) {
        Some(dir) => mytranscript::sharecard::render_to(&card, std::path::Path::new(&dir)),
        None => mytranscript::sharecard::render(&card),
    };
    match r {
        Ok(p) => println!("OK {}", p.display()),
        Err(e) => println!("ERR {e}"),
    }
}
