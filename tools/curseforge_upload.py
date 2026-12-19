"""Uploads a release jar to the CobbleBoosters CurseForge project.

The upload token is read from ~/.curseforge-token (one line; never in the repo, never printed). Without --upload it
only shows what would be sent (a dry run). The notes are the version's CHANGELOG.md section.

    python tools/curseforge_upload.py 0.3.1                     (dry run)
    python tools/curseforge_upload.py 0.3.1 --with 0.3.0        (notes from both versions)
    python tools/curseforge_upload.py 0.3.1 --notes branding/curseforge-notes-0.3.1.md --upload
"""
import json
import sys
import urllib.error
import urllib.request
import uuid
from pathlib import Path

PROJECT_ID = 1887708
API = "https://minecraft.curseforge.com/api"
ROOT = Path(__file__).resolve().parent.parent
RELEASE_TYPE = "beta"
# Required mods on CurseForge, by slug.
REQUIRED = ["cobblemon", "fabric-api", "fabric-language-kotlin", "accessories"]


def token() -> str:
    path = Path.home() / ".curseforge-token"
    value = path.read_text(encoding="utf-8").strip()
    if not value:
        raise SystemExit(f"{path} is empty")
    return value


def get(path: str):
    request = urllib.request.Request(API + path, headers={"X-Api-Token": token(), "User-Agent": "cobbleboosters-upload"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def game_versions() -> list[int]:
    """Minecraft 1.21.1, Fabric, Client and Server, as CurseForge's version ids."""
    types = {t["id"]: t["slug"] for t in get("/game/version-types")}
    versions = get("/game/versions")
    wanted = {
        ("minecraft-1-21", "1.21.1"),
        ("modloader", "Fabric"),
        ("environment", "Client"),
        ("environment", "Server"),
    }
    found = {}
    for v in versions:
        key = (types.get(v["gameVersionTypeID"]), v["name"])
        if key in wanted:
            found[key] = v["id"]
    missing = wanted - found.keys()
    if missing:
        raise SystemExit(f"CurseForge has no version ids for {sorted(missing)}")
    return sorted(found.values())


def changelog(version: str) -> str:
    text = (ROOT / "CHANGELOG.md").read_text(encoding="utf-8")
    start = text.index(f"## {version}\n")
    end = text.find("\n## ", start + 1)
    return text[start:end if end > 0 else None].split("\n", 1)[1].strip()


def notes(version: str, extra: list[str]) -> str:
    """This version's changelog, then each of [extra] under its own heading (their headings one level down)."""
    parts = [changelog(version)]
    for v in extra:
        parts.append(f"### {v}\n\n" + changelog(v).replace("\n### ", "\n#### "))
    return "\n\n".join(parts)


def main():
    argv = sys.argv[1:]
    extra = []
    notes_file = None
    if "--notes" in argv:
        i = argv.index("--notes")
        notes_file = Path(argv[i + 1])
        del argv[i:i + 2]
    if "--with" in argv:
        i = argv.index("--with")
        extra = argv[i + 1].split(",")
        del argv[i:i + 2]
    args = [a for a in argv if not a.startswith("--")]
    if len(args) != 1:
        raise SystemExit(__doc__)
    version = args[0]
    jar = ROOT / "build" / "libs" / f"cobbleboosters-{version}.jar"
    if not jar.exists():
        raise SystemExit(f"no {jar}: build it first")
    metadata = {
        "changelog": notes_file.read_text(encoding="utf-8").strip() if notes_file else notes(version, extra),
        "changelogType": "markdown",
        "displayName": f"CobbleBoosters {version}",
        "gameVersions": game_versions(),
        "releaseType": RELEASE_TYPE,
        "relations": {"projects": [{"slug": s, "type": "requiredDependency"} for s in REQUIRED]},
    }
    print(f"project {PROJECT_ID}, file {jar.name} ({jar.stat().st_size} bytes)")
    print(json.dumps(metadata, indent=2, ensure_ascii=False))
    if "--upload" not in sys.argv:
        print("dry run: nothing sent (add --upload)")
        return

    boundary = uuid.uuid4().hex
    body = b"".join([
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"metadata\"\r\n\r\n".encode(),
        json.dumps(metadata).encode("utf-8"),
        f"\r\n--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{jar.name}\"\r\n"
        f"Content-Type: application/java-archive\r\n\r\n".encode(),
        jar.read_bytes(),
        f"\r\n--{boundary}--\r\n".encode(),
    ])
    request = urllib.request.Request(
        f"{API}/projects/{PROJECT_ID}/upload-file",
        data=body,
        headers={"X-Api-Token": token(), "Content-Type": f"multipart/form-data; boundary={boundary}", "User-Agent": "cobbleboosters-upload"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            print("uploaded:", response.read().decode())
    except urllib.error.HTTPError as e:
        raise SystemExit(f"upload failed: HTTP {e.code}: {e.read().decode(errors='replace')}")


if __name__ == "__main__":
    main()
