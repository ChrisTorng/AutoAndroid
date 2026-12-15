"""Render an attributed, static mirror of upstream NexFlow documentation."""
from pathlib import Path, PurePosixPath
from urllib.parse import urlsplit, urlunsplit, unquote, quote
import html, os, posixpath, re, shutil, subprocess, sys
import markdown
from markdown.extensions.toc import slugify_unicode
from bs4 import BeautifulSoup

src, out = map(Path, sys.argv[1:3])
out.mkdir(parents=True, exist_ok=True)
sha = subprocess.check_output(["git", "-C", str(src), "rev-parse", "HEAD"], text=True).strip()
origin = "https://github.com/ADSFAaron/NexFlow"
mirror = "https://github.com/ChrisTorng/AutoAndroid"
mds = [src / x for x in ("README.md", "README.en.md", "CHANGELOG.md", "PRIVACY.md", "SECURITY.md", "TERMS.md")]
mds += sorted((src / "docs").rglob("*.md"))
mds = [p.relative_to(src).as_posix() for p in mds if p.is_file()]
pages = {p: p[:-3] + ".html" for p in mds}
assets = set()
for p in (src / "docs").rglob("*"):
    if p.is_file() and p.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp", ".svg", ".gif", ".json", ".flow"}:
        rel = p.relative_to(src).as_posix()
        dest = out / rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(p, dest)
        assets.add(rel)

style = """*{box-sizing:border-box}html{color-scheme:light dark}body{font:16px/1.65 system-ui,sans-serif;margin:0}main,header>div{max-width:1050px;margin:auto;padding:20px}header{border-bottom:1px solid #8885}header a{margin-right:14px}a{color:LinkText}img{max-width:100%;height:auto}pre{overflow:auto;background:#8882;padding:14px;border-radius:6px}code{overflow-wrap:anywhere}table{display:block;overflow:auto;border-collapse:collapse}details{margin:12px 0;padding:10px 14px;border:1px solid #8885;border-radius:6px}summary{cursor:pointer}div[align=center] p{margin:12px 0}div[align=center] img{vertical-align:middle}td,th{border:1px solid #8886;padding:7px}blockquote{border-left:3px solid #888;padding-left:12px;margin-left:0}footer{border-top:1px solid #8885;padding-top:12px;font-size:14px}nav{display:flex;flex-wrap:wrap;gap:8px}h1,h2,h3{line-height:1.3;overflow-wrap:anywhere}"""
(out / "style.css").write_text(style, encoding="utf-8")
def local_link(from_page, target):
    return posixpath.relpath(target, posixpath.dirname(from_page) or ".")
def rewrite(value, source, dest):
    try:
        url = urlsplit(value)
    except ValueError:
        return value
    if url.scheme or url.netloc or not url.path or url.path.startswith("/"):
        return value
    target = posixpath.normpath(posixpath.join(posixpath.dirname(source), unquote(url.path)))
    if target.startswith("../") or target == "..":
        return value
    if target in pages or target in assets:
        return urlunsplit(("", "", quote(local_link(dest, pages.get(target, target)), safe="/"), url.query, url.fragment))
    if (src / target).exists():
        kind = "tree" if (src / target).is_dir() else "blob"
        return urlunsplit(("https", "github.com", f"/ADSFAaron/NexFlow/{kind}/{sha}/{quote(target, safe='/')}", url.query, url.fragment))
    return value
def template(title, body, dest):
    css = local_link(dest, "style.css")
    home = local_link(dest, "index.html")
    en = local_link(dest, "README.en.html")
    zh = local_link(dest, "README.html")
    return f"""<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>{html.escape(title)} | NexFlow docs / AutoAndroid</title><link rel="stylesheet" href="{css}"></head><body><header><div><strong>NexFlow documentation</strong> · AutoAndroid mirror<br><nav><a href="{home}">Index</a><a href="{en}">English</a><a href="{zh}">繁體中文</a><a href="{mirror}/releases">AutoAndroid releases</a><a href="{origin}">Original NexFlow</a></nav></div></header><main>{body}<footer>Unofficial documentation mirror. Original NexFlow contributors retain attribution; Apache-2.0. Source <a href="{origin}/tree/{sha}">{sha[:12]}</a>. AutoAndroid builds are independently signed. <a href="{'../' * dest.count('/')}LICENSE">License</a> · <a href="{'../' * dest.count('/')}NOTICE">Notice</a></footer></main></body></html>"""
for name, dest in pages.items():
    raw = (src / name).read_text(encoding="utf-8")
    # GitHub renders Markdown within centered divs and collapsible details.
    # Python-Markdown requires explicit opt-in for each such HTML block.
    raw = re.sub(r'(?im)^([ \t]*<(?:div|details)\b)([^>]*)(>)',
                 lambda m: m[0] if re.search(r'\bmarkdown\s*=', m[2]) else m[1] + m[2] + ' markdown="1"' + m[3], raw)
    rendered = markdown.markdown(raw, extensions=["extra", "toc", "sane_lists"], extension_configs={"toc": {"slugify": slugify_unicode}})
    soup = BeautifulSoup(rendered, "html.parser")
    if name in ("README.md", "README.en.md"):
        assert soup.find("h1", string="NexFlow"), f"{name}: title did not render"
        assert soup.find("img", alt="Platform"), f"{name}: Markdown badges did not render"
        assert soup.find("strong"), f"{name}: emphasis did not render"
        assert not soup.find(string=lambda t: t and "[![Platform]" in t), f"{name}: raw Markdown leaked"
        for details in soup.find_all("details"):
            assert not details.find(string=lambda t: t and "|:---:" in t), f"{name}: raw table inside details"
    for el in soup.find_all(["a", "img"]):
        attr = "href" if el.name == "a" else "src"
        if el.get(attr):
            el[attr] = rewrite(el[attr], name, dest)
    title = next((s.lstrip("# ").strip() for s in raw.splitlines() if s.startswith("# ")), name)
    target = out / dest
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(template(title, str(soup), dest), encoding="utf-8")
links = "".join(f'<li><a href="{quote(dest, safe="/")}">{html.escape(name)}</a></li>' for name, dest in pages.items())
landing = f"""<h1>NexFlow documentation</h1><p>This site mirrors the original NexFlow documentation from a specific upstream revision, without renaming or rewriting the original project. AutoAndroid is an independently signed fork.</p><p><a href="{mirror}/releases">AutoAndroid APK releases</a> · <a href="{origin}/releases">Official NexFlow releases</a></p><h2>Documents</h2><ul>{links}</ul>"""
(out / "index.html").write_text(template("Documentation index", landing, "index.html"), encoding="utf-8")
for filename in ["LICENSE", "NOTICE"]:
    if (src / filename).exists():
        shutil.copyfile(src / filename, out / filename)
(out / ".nojekyll").touch()
print(f"Rendered {len(pages)} documents and copied {len(assets)} assets from {sha}")
