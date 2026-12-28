#!/usr/bin/env python3
"""VISION PC 1.0 - PC version of the VISION assistant (mobile VISION 8.13.0 parity).

Pure Python 3 standard library. Local server on 127.0.0.1 only, HUD in the
browser. API keys live ONLY in data/config.json on this PC, entered by the
user in the app (API section). They are never part of this package and are
only sent to the provider the user picked.
"""
import json, os, sys, time, uuid, webbrowser, threading, socket
import urllib.request, urllib.error, urllib.parse
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from urllib.parse import urlparse, parse_qs, unquote

VERSION = "2.0"
BASE = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.join(BASE, "web")
# In the Tauri edition the shell passes VISION_PC_DATA pointing at the OS
# app-data folder (writable even when the program is installed into
# Program Files). The plain 1.0.1 layout (data/ next to the script) is the
# fallback and stays unchanged.
DATA = os.environ.get("VISION_PC_DATA") or os.path.join(BASE, "data")
CONFIG = os.path.join(DATA, "config.json")
MEMORY = os.path.join(DATA, "memory.json")
PORT = 8770
os.makedirs(DATA, exist_ok=True)

# ---------------------------------------------------------------- providers
# Same providers, endpoints and default models as mobile VISION (AiProviders).
PROVIDERS = {
    "openrouter": {
        "name": "OpenRouter", "tier": "free",
        "base": "https://openrouter.ai/api/v1", "kind": "openai",
        "model": "openrouter/free",
        "models": ["openrouter/free", "google/gemma-4-31b-it:free",
                   "nvidia/nemotron-3-ultra-550b-a55b:free",
                   "nvidia/nemotron-3.5-lightning:free", "liquid/lfm-3-1.7b:free"],
        "guide_en": "Get a key at openrouter.ai (Keys -> Create Key). Free models have limits, so they rotate with other free providers.",
        "guide_sk": "Kluc ziskas na openrouter.ai (Keys -> Create Key). Free modely maju limity, preto sa striedaju s ostatnymi free providermi.",
    },
    "nvidia": {
        "name": "NVIDIA", "tier": "free",
        "base": "https://integrate.api.nvidia.com/v1", "kind": "openai",
        "model": "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning",
        "models": ["nvidia/nemotron-3-nano-omni-30b-a3b-reasoning",
                   "nvidia/nemotron-3.5-lightning-30b-a3b",
                   "nvidia/nemotron-3.5-super-vl-120b-a12b",
                   "nvidia/nemotron-3-ultra-550b-a55b",
                   "nvidia/nemotron-3-nano-30b-a3b",
                   "nvidia/llama-3.3-nemotron-super-49b-v1.5"],
        "guide_en": "Get a key at build.nvidia.com (sign in, pick a model, Get API Key).",
        "guide_sk": "Kluc ziskas na build.nvidia.com (prihlas sa, vyber model, Get API Key).",
    },
    "google": {
        "name": "Google Gemini", "tier": "free",
        "base": "https://generativelanguage.googleapis.com/v1beta", "kind": "gemini",
        "model": "gemini-flash-lite-latest",
        "models": ["gemini-flash-lite-latest", "gemini-3.5-flash-lite",
                   "gemini-3.8-flash", "gemini-3.6-flash"],
        "guide_en": "Use your Google AI Studio API key. Billing and limits depend on your Google project.",
        "guide_sk": "Pouzij API kluc z Google AI Studio. Cena a limity zavisia od tvojho Google projektu.",
    },
    "groq": {
        "name": "Groq (Free tier)", "tier": "free",
        "base": "https://api.groq.com/openai/v1", "kind": "openai",
        "model": "openai/gpt-oss-120b",
        "models": ["openai/gpt-oss-120b", "openai/gpt-oss-20b", "qwen/qwen3.8-27b"],
        "guide_en": "Groq has a free plan with per-model limits; exceeding a limit returns 429. Get a key at console.groq.com.",
        "guide_sk": "Groq ma bezplatny plan s limitmi podla modelu; po prekroceni vrati 429. Kluc ziskas na console.groq.com.",
    },
    "cloudflare": {
        "name": "Cloudflare Workers AI", "tier": "paid",
        "base": "https://api.cloudflare.com/client/v4", "kind": "cloudflare",
        "model": "@cf/meta/llama-3.1-8b-instruct",
        "models": ["@cf/meta/llama-3.1-8b-instruct", "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
                   "@cf/qwen/qwen2.5-coder-32b-instruct"],
        "guide_en": "Requires an Account ID and an API token with Workers AI Read + Edit. 10,000 Neurons/day free; above that it is metered. Stays off until you enable it.",
        "guide_sk": "Vyzaduje Account ID a API token s opravneniami Workers AI Read + Edit. 10 000 Neurons denne zadarmo; nad limit sa uctuje spotreba. Ostane vypnuty, kym ho nezapnes.",
    },
    "claude": {
        "name": "Claude", "tier": "paid",
        "base": "https://api.anthropic.com/v1", "kind": "claude",
        "model": "claude-sonnet-5-6",
        "models": ["claude-sonnet-5-6", "claude-opus-5-6", "claude-sonnet-5-5",
                   "claude-haiku-5-5", "claude-opus-5-5", "claude-fable-5-2"],
        "guide_en": "Paid. Get a key at console.anthropic.com (API Keys). In Auto mode it is tried after the free options.",
        "guide_sk": "Plateny. Kluc ziskas na console.anthropic.com (API Keys). V rezime Auto sa skusi az po free moznostiach.",
    },
    "openai": {
        "name": "OpenAI", "tier": "paid",
        "base": "https://api.openai.com/v1", "kind": "openai",
        "model": "gpt-6-luna",
        "models": ["gpt-6.3-astra", "gpt-6.2-sol", "gpt-6.1-terra", "gpt-6-luna",
                   "gpt-5-mini", "gpt-5", "gpt-4o-mini"],
        "guide_en": "Paid. Get a key at platform.openai.com (API keys). In Auto mode it is tried after the free options.",
        "guide_sk": "Plateny. Kluc ziskas na platform.openai.com (API keys). V rezime Auto sa skusi az po free moznostiach.",
    },
    "custom": {
        "name": "Another AI (Custom)", "tier": "custom",
        "base": "", "kind": "openai",
        "model": "",
        "models": [],
        "guide_en": "Any service with an OpenAI-style address (.../v1). Price depends on the service, so it runs only while enabled.",
        "guide_sk": "Lubovolna sluzba s OpenAI-style adresou (.../v1). Cena podla sluzby, preto bezi len ked je zapnuta.",
    },
}
# Auto router order: FREE FIRST (as on mobile), then metered/paid, then custom.
AUTO_ORDER = ["openrouter", "nvidia", "google", "groq",
              "cloudflare", "claude", "openai", "custom"]
FREE_IDS = ["openrouter", "nvidia", "google", "groq"]

DEFAULT_SETTINGS = {
    "ui_lang": "en",          # EN is the base language, SK optional
    "user_name": "",          # neutral by default - no name until the user sets one
    "voice_lang": "sk-SK",
    "speak_answers": True,
    "voice_rate": 1.0,
}

SYSTEM_EN = ("You are VISION, an Autonomous Intelligence System - a personal AI "
             "assistant. Be intelligent, calm, polite, precise and independent, "
             "with a dry touch of humour. Admit what you do not know. Answer in "
             "the language the user writes in.")
SYSTEM_SK = ("Si VISION, autonomny inteligentny system - osobny AI asistent. "
             "Bud inteligentny, pokojny, zdvorily, presny a samostatny, s jemnym "
             "suchym humorom. Priznej, co nevies. Odpovedaj v jazyku, ktorym "
             "pouztivatel pise (slovencina bez diakritiky je v poriadku).")

# ------------------------------------------------------------------- storage
_lock = threading.Lock()

def _load_json(path, default):
    try:
        with open(path, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return default

def _save_json(path, data):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
    os.replace(tmp, path)

def load_config():
    cfg = _load_json(CONFIG, {})
    cfg.setdefault("keys", {})        # provider_id -> api key (local only!)
    cfg.setdefault("accounts", {})    # provider_id -> extra id (cloudflare account id)
    cfg.setdefault("enabled", {})     # provider_id -> bool
    cfg.setdefault("models", {})      # provider_id -> chosen model
    cfg.setdefault("custom_base", "")
    cfg.setdefault("settings", dict(DEFAULT_SETTINGS))
    for k, v in DEFAULT_SETTINGS.items():
        cfg["settings"].setdefault(k, v)
    return cfg

def save_config(cfg):
    with _lock:
        _save_json(CONFIG, cfg)

def load_memory():
    mem = _load_json(MEMORY, {"facts": []})
    mem.setdefault("facts", [])
    return mem

def save_memory(mem):
    with _lock:
        _save_json(MEMORY, mem)

def provider_enabled(cfg, pid):
    """Free providers are on by default (they still need a key); metered/paid
    and custom stay off until the user enables them - same rule as on mobile."""
    if pid in cfg["enabled"]:
        return bool(cfg["enabled"][pid])
    return PROVIDERS[pid]["tier"] == "free"

def provider_model(cfg, pid):
    return cfg["models"].get(pid) or PROVIDERS[pid]["model"]

def provider_base(cfg, pid):
    if pid == "custom":
        return (cfg.get("custom_base") or "").rstrip("/")
    return PROVIDERS[pid]["base"]

# ------------------------------------------------------------------ http out
def http_json(url, payload=None, headers=None, timeout=90, method=None):
    data = None
    hdrs = {"Content-Type": "application/json", "User-Agent": "VISION-PC/1.0"}
    if headers:
        hdrs.update(headers)
    if payload is not None:
        data = json.dumps(payload).encode("utf-8")
        method = method or "POST"
    req = urllib.request.Request(url, data=data, headers=hdrs, method=method or "GET")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, json.loads(r.read().decode("utf-8", "replace"))
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", "replace")[:600]
        try:
            parsed = json.loads(body)
        except Exception:
            parsed = {"raw": body}
        return e.code, parsed
    except Exception as e:
        return 0, {"error": str(e)}

def err_text(status, body):
    if isinstance(body, dict):
        err = body.get("error")
        if isinstance(err, dict) and err.get("message"):
            return "HTTP %s: %s" % (status, err["message"])
        if isinstance(err, str):
            return "HTTP %s: %s" % (status, err)
        if body.get("raw"):
            return "HTTP %s: %s" % (status, body["raw"][:200])
    return "HTTP %s" % status

# ------------------------------------------------------------- provider calls
def call_openai_style(cfg, pid, messages, model):
    key = cfg["keys"].get(pid, "")
    base = provider_base(cfg, pid)
    if not base:
        return None, "No endpoint address set."
    headers = {}
    if key:
        headers["Authorization"] = "Bearer " + key
    if pid == "openrouter":
        headers["X-Title"] = "VISION PC"
    status, body = http_json(base + "/chat/completions",
                             {"model": model, "messages": messages}, headers)
    if status == 200:
        try:
            return body["choices"][0]["message"]["content"], None
        except Exception:
            return None, "Unexpected response shape."
    return None, err_text(status, body)

def call_gemini(cfg, pid, messages, model):
    key = cfg["keys"].get(pid, "")
    system = "\n".join(m["content"] for m in messages if m["role"] == "system")
    contents = []
    for m in messages:
        if m["role"] == "system":
            continue
        contents.append({"role": "model" if m["role"] == "assistant" else "user",
                         "parts": [{"text": m["content"]}]})
    payload = {"contents": contents}
    if system:
        payload["systemInstruction"] = {"parts": [{"text": system}]}
    url = "%s/models/%s:generateContent" % (PROVIDERS[pid]["base"], model)
    status, body = http_json(url, payload, {"x-goog-api-key": key})
    if status == 200:
        try:
            parts = body["candidates"][0]["content"]["parts"]
            return "".join(p.get("text", "") for p in parts), None
        except Exception:
            return None, "Unexpected response shape."
    return None, err_text(status, body)

def call_claude(cfg, pid, messages, model):
    key = cfg["keys"].get(pid, "")
    system = "\n".join(m["content"] for m in messages if m["role"] == "system")
    msgs = [{"role": m["role"], "content": m["content"]}
            for m in messages if m["role"] in ("user", "assistant")]
    payload = {"model": model, "max_tokens": 2048, "messages": msgs}
    if system:
        payload["system"] = system
    status, body = http_json(PROVIDERS[pid]["base"] + "/messages", payload,
                             {"x-api-key": key, "anthropic-version": "2023-06-01"})
    if status == 200:
        try:
            return "".join(b.get("text", "") for b in body["content"]), None
        except Exception:
            return None, "Unexpected response shape."
    return None, err_text(status, body)

def call_cloudflare(cfg, pid, messages, model):
    key = cfg["keys"].get(pid, "")
    account = cfg["accounts"].get(pid, "")
    if not account:
        return None, "Cloudflare Account ID is missing."
    url = "%s/accounts/%s/ai/run/%s" % (PROVIDERS[pid]["base"], account, model)
    status, body = http_json(url, {"messages": messages},
                             {"Authorization": "Bearer " + key})
    if status == 200:
        try:
            return body["result"]["response"], None
        except Exception:
            return None, "Unexpected response shape."
    return None, err_text(status, body)

CALLERS = {"openai": call_openai_style, "gemini": call_gemini,
           "claude": call_claude, "cloudflare": call_cloudflare}

def call_provider(cfg, pid, messages, model=None):
    model = model or provider_model(cfg, pid)
    return CALLERS[PROVIDERS[pid]["kind"]](cfg, pid, messages, model)

def list_models(cfg, pid):
    """Best-effort live model catalog, mirroring mobile ProviderModelDiscovery."""
    key = cfg["keys"].get(pid, "")
    kind = PROVIDERS[pid]["kind"]
    if kind == "gemini":
        status, body = http_json(PROVIDERS[pid]["base"] + "/models?pageSize=1000",
                                 headers={"x-goog-api-key": key}, method="GET")
        if status == 200:
            return [m["name"].replace("models/", "") for m in body.get("models", [])], None
        return None, err_text(status, body)
    if kind == "claude":
        status, body = http_json(PROVIDERS[pid]["base"] + "/models?limit=1000",
                                 headers={"x-api-key": key,
                                          "anthropic-version": "2023-06-01"}, method="GET")
        if status == 200:
            return [m["id"] for m in body.get("data", [])], None
        return None, err_text(status, body)
    if kind == "cloudflare":
        account = cfg["accounts"].get(pid, "")
        if not account:
            return None, "Cloudflare Account ID is missing."
        url = "%s/accounts/%s/ai/models/search" % (PROVIDERS[pid]["base"], account)
        status, body = http_json(url, headers={"Authorization": "Bearer " + key}, method="GET")
        if status == 200:
            return [m["name"] for m in body.get("result", [])], None
        return None, err_text(status, body)
    base = provider_base(cfg, pid)
    if not base:
        return None, "No endpoint address set."
    headers = {"Authorization": "Bearer " + key} if key else {}
    status, body = http_json(base + "/models", headers=headers, method="GET")
    if status == 200:
        return [m["id"] for m in body.get("data", [])], None
    return None, err_text(status, body)

# -------------------------------------------------------------------- router
def build_messages(cfg, history, user_text):
    lang = cfg["settings"].get("ui_lang", "en")
    system = SYSTEM_SK if lang == "sk" else SYSTEM_EN
    name = (cfg["settings"].get("user_name") or "").strip()
    if name:
        system += "\nThe user's name is %s." % name
    mem = load_memory()
    if mem["facts"]:
        facts = "\n".join("- " + f["text"] for f in mem["facts"])
        system += ("\nKnown facts about the user (long-term memory):\n" + facts)
    msgs = [{"role": "system", "content": system}]
    for m in history[-20:]:
        if m.get("role") in ("user", "assistant") and m.get("content"):
            msgs.append({"role": m["role"], "content": m["content"]})
    msgs.append({"role": "user", "content": user_text})
    return msgs

def route_chat(cfg, history, user_text, mode, want_provider, want_model):
    """Auto = FREE FIRST with fallback (simple, functional version of the
    mobile router): try each enabled provider that has a key, in order,
    and move on when one fails. Manual mode tries only the chosen one."""
    messages = build_messages(cfg, history, user_text)
    if mode == "manual" and want_provider in PROVIDERS:
        order = [want_provider]
    else:
        order = AUTO_ORDER
    tried = []
    for pid in order:
        if not provider_enabled(cfg, pid):
            tried.append({"provider": pid, "ok": False, "error": "disabled"})
            continue
        if not cfg["keys"].get(pid):
            tried.append({"provider": pid, "ok": False, "error": "no key"})
            continue
        if pid == "custom" and not provider_base(cfg, pid):
            tried.append({"provider": pid, "ok": False, "error": "no endpoint"})
            continue
        model = want_model if (mode == "manual" and want_provider == pid) else None
        model = model or provider_model(cfg, pid)
        t0 = time.time()
        reply, err = call_provider(cfg, pid, messages, model)
        ms = int((time.time() - t0) * 1000)
        if reply:
            tried.append({"provider": pid, "model": model, "ok": True, "ms": ms})
            return {"reply": reply, "provider": pid,
                    "provider_name": PROVIDERS[pid]["name"],
                    "model": model, "tried": tried}
        tried.append({"provider": pid, "model": model, "ok": False,
                      "error": err or "empty reply", "ms": ms})
    return {"error": "no_provider", "tried": tried}

# -------------------------------------------------------------------- server
class Handler(SimpleHTTPRequestHandler):
    server_version = "VISION-PC/" + VERSION

    def log_message(self, fmt, *args):
        pass

    def _json(self, obj, code=200):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _body(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n <= 0:
            return {}
        try:
            return json.loads(self.rfile.read(n).decode("utf-8"))
        except Exception:
            return {}

    # ------------------------------------------------------------ GET
    def do_GET(self):
        path = urlparse(self.path).path
        if path == "/api/state":
            return self._api_state()
        if path == "/api/memory":
            return self._json(load_memory())
        if path == "/api/models":
            qs = parse_qs(urlparse(self.path).query)
            pid = (qs.get("provider") or [""])[0]
            if pid not in PROVIDERS:
                return self._json({"error": "unknown provider"}, 400)
            models, err = list_models(load_config(), pid)
            if models is None:
                return self._json({"error": err}, 502)
            return self._json({"provider": pid, "models": models})
        if path in ("/", "/index.html"):
            self.path = "/index.html"
        return SimpleHTTPRequestHandler.do_GET(self)

    def _api_state(self):
        cfg = load_config()
        provs = []
        for pid in AUTO_ORDER:
            p = PROVIDERS[pid]
            provs.append({
                "id": pid, "name": p["name"], "tier": p["tier"],
                "has_key": bool(cfg["keys"].get(pid)),
                "key_hint": ("..." + cfg["keys"][pid][-4:]) if cfg["keys"].get(pid) else "",
                "enabled": provider_enabled(cfg, pid),
                "model": provider_model(cfg, pid),
                "models": p["models"],
                "account": cfg["accounts"].get(pid, ""),
                "guide_en": p["guide_en"], "guide_sk": p["guide_sk"],
                "needs_account": pid == "cloudflare",
                "needs_base": pid == "custom",
            })
        import platform
        self._json({
            "version": VERSION,
            "settings": cfg["settings"],
            "custom_base": cfg.get("custom_base", ""),
            "providers": provs,
            "memory_count": len(load_memory()["facts"]),
            "system": {"os": platform.system() + " " + platform.release(),
                       "python": sys.version.split()[0],
                       "host": socket.gethostname()},
        })

    # ------------------------------------------------------------ POST
    def do_POST(self):
        path = urlparse(self.path).path
        data = self._body()
        cfg = load_config()

        if path == "/api/chat":
            res = route_chat(cfg, data.get("history") or [], data.get("text", ""),
                             data.get("mode", "auto"), data.get("provider"),
                             data.get("model"))
            return self._json(res, 200 if "reply" in res else 502)

        if path == "/api/settings":
            for k in DEFAULT_SETTINGS:
                if k in data:
                    cfg["settings"][k] = data[k]
            save_config(cfg)
            return self._json({"ok": True, "settings": cfg["settings"]})

        if path == "/api/key":
            pid = data.get("provider")
            if pid not in PROVIDERS:
                return self._json({"error": "unknown provider"}, 400)
            key = (data.get("key") or "").strip()
            if key:
                cfg["keys"][pid] = key
            else:
                cfg["keys"].pop(pid, None)
            if "account" in data:
                cfg["accounts"][pid] = (data.get("account") or "").strip()
            if pid == "custom" and "base" in data:
                cfg["custom_base"] = (data.get("base") or "").strip()
            save_config(cfg)
            return self._json({"ok": True})

        if path == "/api/provider":
            pid = data.get("provider")
            if pid not in PROVIDERS:
                return self._json({"error": "unknown provider"}, 400)
            if "enabled" in data:
                cfg["enabled"][pid] = bool(data["enabled"])
            if "model" in data and data["model"]:
                cfg["models"][pid] = data["model"]
            save_config(cfg)
            return self._json({"ok": True})

        if path == "/api/test":
            pid = data.get("provider")
            if pid not in PROVIDERS:
                return self._json({"error": "unknown provider"}, 400)
            if not cfg["keys"].get(pid):
                return self._json({"ok": False, "error": "no key"})
            msgs = [{"role": "user", "content": "Reply with exactly: OK"}]
            reply, err = call_provider(cfg, pid, msgs)
            if reply:
                return self._json({"ok": True, "reply": reply[:80],
                                   "model": provider_model(cfg, pid)})
            return self._json({"ok": False, "error": err or "empty reply"})

        if path == "/api/memory":
            mem = load_memory()
            text = (data.get("text") or "").strip()
            if not text:
                return self._json({"error": "empty fact"}, 400)
            fact = {"id": uuid.uuid4().hex[:12], "text": text,
                    "ts": int(time.time())}
            mem["facts"].append(fact)
            save_memory(mem)
            return self._json({"ok": True, "fact": fact})

        if path == "/api/weather":
            return self._weather(data)

        return self._json({"error": "not found"}, 404)

    def do_PUT(self):
        path = urlparse(self.path).path
        if path == "/api/memory":
            data = self._body()
            mem = load_memory()
            for f in mem["facts"]:
                if f["id"] == data.get("id"):
                    f["text"] = (data.get("text") or "").strip()
                    save_memory(mem)
                    return self._json({"ok": True})
            return self._json({"error": "not found"}, 404)
        return self._json({"error": "not found"}, 404)

    def do_DELETE(self):
        path = urlparse(self.path).path
        if path == "/api/memory":
            qs = parse_qs(urlparse(self.path).query)
            fid = (qs.get("id") or [""])[0]
            mem = load_memory()
            if fid == "ALL":
                mem["facts"] = []
            else:
                mem["facts"] = [f for f in mem["facts"] if f["id"] != fid]
            save_memory(mem)
            return self._json({"ok": True})
        if path == "/api/data":
            save_memory({"facts": []})
            cfg = load_config()
            cfg["keys"] = {}
            save_config(cfg)
            return self._json({"ok": True})
        return self._json({"error": "not found"}, 404)

    # ------------------------------------------------------------ weather
    def _weather(self, data):
        city = (data.get("city") or "").strip()
        if not city:
            return self._json({"error": "empty city"}, 400)
        q = urllib.parse.urlencode({"name": city, "count": 1,
                                    "language": "en", "format": "json"})
        status, body = http_json("https://geocoding-api.open-meteo.com/v1/search?" + q,
                                 method="GET", timeout=20)
        try:
            r = body["results"][0]
        except Exception:
            return self._json({"error": "city not found"}, 404)
        q2 = urllib.parse.urlencode({
            "latitude": r["latitude"], "longitude": r["longitude"],
            "current": "temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m",
            "daily": "temperature_2m_max,temperature_2m_min,weather_code",
            "forecast_days": 5, "timezone": "auto"})
        status, w = http_json("https://api.open-meteo.com/v1/forecast?" + q2,
                              method="GET", timeout=20)
        if status != 200:
            return self._json({"error": err_text(status, w)}, 502)
        return self._json({"place": r.get("name"), "country": r.get("country"),
                           "current": w.get("current"), "daily": w.get("daily")})

def main():
    os.chdir(WEB)
    srv = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    url = "http://127.0.0.1:%d/" % PORT
    print("VISION PC %s running at %s (Ctrl+C to stop)" % (VERSION, url))
    if "--no-open" not in sys.argv:
        threading.Timer(0.6, lambda: webbrowser.open(url)).start()
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        print("\nVISION PC stopped.")

if __name__ == "__main__":
    main()
