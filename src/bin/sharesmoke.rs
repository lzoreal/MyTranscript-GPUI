// 冒烟：直接调 sharecard::render 落一张样张，验证 System.Drawing 管线可用。
fn main() {
    let card = gpui_probe::sharecard::Card {
        show: "The Rest Is History",
        en: "And so they had a very high opinion of him, which is why the whole thing collapsed.",
        zh: "所以他们对他的评价很高，这也是整件事崩掉的原因。",
        time: "00:08:13",
        stem: "cue-smoke".into(),
    };
    match gpui_probe::sharecard::render(&card) {
        Ok(p) => println!("OK {}", p.display()),
        Err(e) => println!("ERR {e}"),
    }
}
