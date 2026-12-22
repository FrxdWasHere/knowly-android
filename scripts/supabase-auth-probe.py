#!/usr/bin/env python3
"""Anonymous Supabase Auth reachability proof (docs/SUPABASE-AUTH.md).

Reads SUPABASE_URL / SUPABASE_PUBLISHABLE_KEY from the environment and
makes two credential-free GETs carrying only the public publishable
key (the same key every client ships):

  GET /auth/v1/health    endpoint answers at all
  GET /auth/v1/settings  key is accepted by the gateway, and the
                         project's public auth posture (signup
                         disabled? email autoconfirm?) -- the two
                         facts that decide which login flow a real
                         sign-in will exercise

No user credentials, no session, no study data. Prints HTTP statuses
and those two booleans only -- never the key, never the project URL,
never the response body.

Exit codes: 0 = both endpoints answered 2xx; 2 = config absent/invalid
(no request made, login is fail-closed); 1 = a request failed or
answered non-2xx (e.g. 401 = the key is not accepted for this project).
"""
import base64
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request


def config_problem(url, key):
    """Mirror CloudConfig validation; messages never echo values."""
    parsed = urllib.parse.urlparse(url)
    if parsed.scheme != "https" or not parsed.hostname:
        return "URL must be an https project origin"
    if parsed.username or parsed.password or parsed.query or parsed.fragment:
        return "URL must not embed credentials, a query, or a fragment"
    if parsed.path not in ("", "/"):
        return "URL must be the project origin, no path"
    if any(ch.isspace() for ch in key):
        return "key must not contain whitespace"
    if key.startswith("sb_secret_"):
        return "key must be publishable/anon, never secret/service-role"
    if key.startswith("sb_publishable_"):
        return None
    role = jwt_role(key)
    if role == "service_role":
        return "key must be publishable/anon, never secret/service-role"
    if role in ("anon", "authenticated"):
        return None
    return "key is not a recognised publishable/anon key"


def jwt_role(key):
    parts = key.split(".")
    if len(parts) != 3:
        return None
    segment = parts[1]
    segment += "=" * (-len(segment) % 4)
    try:
        payload = json.loads(base64.urlsafe_b64decode(segment))
    except Exception:
        return None
    role = payload.get("role")
    return role if isinstance(role, str) else None


def get(url, key):
    request = urllib.request.Request(
        url,
        headers={"apikey": key, "Authorization": "Bearer " + key,
                 "Accept": "application/json"},
        method="GET",
    )
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as error:
        return error.code, b""


def main():
    url = os.environ.get("SUPABASE_URL", "").strip().rstrip("/")
    key = os.environ.get("SUPABASE_PUBLISHABLE_KEY", "").strip()
    if not url or not key:
        print("NOT CONFIGURED: SUPABASE_URL / SUPABASE_PUBLISHABLE_KEY absent; "
              "no request made (login fail-closed).")
        return 2
    problem = config_problem(url, key)
    if problem:
        print("INVALID CONFIG: %s; no request made." % problem)
        return 2
    try:
        health_status, _ = get(url + "/auth/v1/health", key)
        settings_status, settings_body = get(url + "/auth/v1/settings", key)
    except Exception as error:  # class name only; messages can embed the host
        print("UNREACHABLE: %s" % type(error).__name__)
        return 1
    print("REACHABLE: GET /auth/v1/health -> HTTP %d" % health_status)
    print("SETTINGS: GET /auth/v1/settings -> HTTP %d" % settings_status)
    if settings_status == 401:
        print("KEY REJECTED: the gateway does not accept this key for "
              "this project (wrong key or wrong project URL).")
    elif 200 <= settings_status < 300:
        # Only the two posture booleans leave this script.
        try:
            settings = json.loads(settings_body)
        except Exception:
            settings = {}
        print("  disable_signup=%s mailer_autoconfirm=%s" % (
            settings.get("disable_signup"),
            settings.get("mailer_autoconfirm")))
    ok = 200 <= health_status < 300 and 200 <= settings_status < 300
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
