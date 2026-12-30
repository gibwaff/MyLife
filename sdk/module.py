"""MyLife module v1 developer tools. Requires Python 3.9+."""
import argparse
import functools
import hashlib
import http.server
import io
import json
from pathlib import Path
import re
import stat
import struct
import tempfile
import zipfile

SDK = Path(__file__).with_name("sdk.js")
NAME = re.compile(r"[a-z0-9][a-z0-9_-]{0,59}\.(html|js|css|json|wasm|png|txt)")
IDENT = re.compile(r"[a-z][a-z0-9-]{0,28}(\.[a-z][a-z0-9-]{0,28}){1,2}")
LIMIT = 4 * 1024**2

def check(ok, message):
    if not ok:
        raise ValueError(message)

def digest(data):
    return hashlib.sha256(data).hexdigest()

def encode(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode()

def validate(raw):
    check(len(raw) <= LIMIT, "Archive exceeds 4 MiB")
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        infos = archive.infolist()
        check(2 <= len(infos) <= 64 and not archive.comment, "Invalid archive directory")
        files = {}
        total = 0
        for info in infos:
            check(NAME.fullmatch(info.filename) and info.filename not in files, "Invalid or duplicate filename")
            check(stat.S_IFMT(info.external_attr >> 16) in (0, stat.S_IFREG), "Regular files required")
            total += info.file_size
            check(info.file_size <= 2*1024**2 and total <= 8*1024**2, "Unpacked size limit exceeded")
            files[info.filename] = archive.read(info)
    manifest = json.loads(files.pop("manifest.json"))
    check(IDENT.fullmatch(manifest["id"]), "Invalid module ID")
    check(manifest["apiVersion"] == 1 and manifest["dataSchema"] >= 1 and manifest["versionCode"] > 0, "Invalid version")
    check(all(isinstance(manifest[k],str) and 1 <= len(manifest[k]) <= 160 for k in ("name","version","license","author","sourceUrl")), "Missing package metadata")
    check(manifest["permissions"] in ([],["storage"]), "Unsupported permissions")
    if "todayCard" in manifest:
        check(type(manifest["todayCard"]) is int and manifest["todayCard"] == 1 and manifest["permissions"] == ["storage"], "Unsupported Today card")
    check(manifest["entry"] == "index.html" and manifest["icon"].endswith(".png"), "Expected HTML entry and PNG icon")
    check(all(k in files for k in ("index.html",manifest["icon"],"license.txt")), "Missing required file")
    icon = files[manifest["icon"]]
    check(len(icon) >= 24 and icon[:16] == bytes.fromhex("89504e470d0a1a0a0000000d49484452"), "Expected PNG icon")
    check(all(1 <= dim <= 256 for dim in struct.unpack(">II",icon[16:24])), "Icon exceeds 256 x 256")
    check(files["license.txt"].strip(), "Missing license text")
    check(manifest["hashes"] == {k:digest(v) for k,v in files.items()}, "File checksum mismatch")
    return manifest

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="action",required=True)
    pack = commands.add_parser("pack")
    pack.add_argument("project",type=Path)
    pack.add_argument("output",type=Path)
    pack.add_argument("--url",help="Tagged GitHub release asset URL")
    pack.add_argument("--index",type=Path,help="Write a single-entry catalogue to this file")
    verify = commands.add_parser("verify")
    verify.add_argument("package",type=Path)
    serve = commands.add_parser("preview")
    serve.add_argument("project",type=Path)
    serve.add_argument("--port",type=int,default=8090)
    args = parser.parse_args()
    if args.action == "verify":
        raw=args.package.read_bytes()
        print(validate(raw)["id"], digest(raw))
        return
    files = {}
    for path in (args.project/"web").iterdir():
        check(path.is_file() and not path.is_symlink() and NAME.fullmatch(path.name), f"Invalid file: {path.name}")
        files[path.name] = path.read_bytes()
    check("sdk.js" not in files and "manifest.json" not in files,"Reserved filename")
    files["sdk.js"] = SDK.read_bytes()
    manifest=json.loads((args.project/"manifest.json").read_text(encoding="utf-8"))
    manifest["hashes"]={k:digest(v) for k,v in files.items()}
    files["manifest.json"]=encode(manifest)
    stream=io.BytesIO()
    with zipfile.ZipFile(stream,"w") as archive:
        for name,value in sorted(files.items()):
            info=zipfile.ZipInfo(name,(1980,1,1,0,0,0))
            info.create_system=3
            info.external_attr=0o100644 << 16
            archive.writestr(info,value)
    raw=stream.getvalue()
    validate(raw)
    if args.action=="preview":
        with tempfile.TemporaryDirectory() as tmp:
            for name,value in files.items():
                (Path(tmp)/name).write_bytes(value)
            handler=functools.partial(http.server.SimpleHTTPRequestHandler,directory=tmp)
            with http.server.ThreadingHTTPServer(("127.0.0.1",args.port),handler) as server:
                print(f"http://127.0.0.1:{args.port}/",flush=True)
                server.serve_forever()
        return
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_bytes(raw)
    del manifest["hashes"]
    manifest.update(sha256=digest(raw),size=len(raw))
    if args.url:
        check(args.url.startswith(manifest["sourceUrl"]+"/releases/download/"),"URL must belong to the author repository")
        manifest["url"]=args.url
    if args.index:
        args.index.write_bytes(encode([manifest]))
    print(manifest["id"],digest(raw))

if __name__=="__main__":
    try:
        main()
    except (ValueError,OSError,KeyError,zipfile.BadZipFile) as exc:
        raise SystemExit(f"Module error: {exc}")
