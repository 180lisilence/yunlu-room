# -*- coding: utf-8 -*-
import io, sys, json, urllib.request, urllib.error

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

ENV = "E:\\workaddress\\github-token.env"
tok = user = ""
for line in open(ENV, encoding="utf-8"):
    if line.startswith("GITHUB_TOKEN="):
        tok = line.strip().split("=", 1)[1]
    elif line.startswith("GITHUB_USER="):
        user = line.strip().split("=", 1)[1]

OWNER, REPO = "180lisilence", "yunlu-room"


def req(method, url, data=None, ctype="application/json"):
    r = urllib.request.Request(url, method=method, data=data)
    r.add_header("Authorization", f"Bearer {tok}")
    r.add_header("Accept", "application/vnd.github+json")
    r.add_header("User-Agent", user or "deploy")
    if ctype:
        r.add_header("Content-Type", ctype)
    try:
        with urllib.request.urlopen(r, timeout=30) as resp:
            return resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")


st, body = req("GET", f"https://api.github.com/repos/{OWNER}/{REPO}/releases?per_page=100")
rels = {x["tag_name"]: x["id"] for x in json.loads(body)}
print("release ids:", {k: rels[k] for k in ("v3.1.0.002", "v3.1.0.003", "v3.1.0.005")})

# exclude 002/003 from latest
for tag in ("v3.1.0.002", "v3.1.0.003"):
    rid = rels[tag]
    payload = json.dumps({"make_latest": "false"}).encode()
    st, body = req("PATCH", f"https://api.github.com/repos/{OWNER}/{REPO}/releases/{rid}", payload)
    print(f"exclude {tag}: HTTP {st}")

# mark 005 latest
rid5 = rels["v3.1.0.005"]
payload = json.dumps({"make_latest": "true"}).encode()
st, body = req("PATCH", f"https://api.github.com/repos/{OWNER}/{REPO}/releases/{rid5}", payload)
print(f"mark 005 latest: HTTP {st}")

st, body = req("GET", f"https://api.github.com/repos/{OWNER}/{REPO}/releases/latest")
latest = json.loads(body)
print("LATEST NOW:", latest["tag_name"], latest["html_url"])
print("DONE")
