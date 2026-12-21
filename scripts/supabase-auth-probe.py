#!/usr/bin/env python3
"""Anonymous Supabase Auth reachability proof (docs/SUPABASE-AUTH.md).

Reads SUPABASE_URL / SUPABASE_PUBLISHABLE_KEY from the environment and
GETs <url>/auth/v1/health with only the public publishable key. No user
credentials, no session, no study data. Prints the HTTP status only —
never the key, never the response body.

Exit codes: 0 = endpoint answered 2xx; 2 = config absent/invalid (no
request made, login is fail-closed); 1 = request failed or non-2xx.
"""
import os
import sys
import urllib.error
import urllib.request


def main() -> int:
    url = os.environ.get("SUPABASE_URL", "").strip().rstrip("/")
    key = os.environ.get("SUPABASE_PUBLISHABLE_KEY", "").strip()
    if not url or not key:
        print("NOT CONFIGURED: SUPABASE_URL / SUPABASE_PUBLISHABLE_KEY absent; "
              "no request made (login fail-closed).")
        return 2
    if not url.startswith("https://") or key.startswith("sb_secret_"):
        print("INVALID CONFIG: URL must be https and the key must be the "
              "publishable/anon key, never a secret/service-role key.")
        return 2
    request = urllib.request.Request(
        url + "/auth/v1/health",
        headers={"apikey": key, "Authorization": "Bearer " + key,
                 "Accept": "application/json"},
        method="GET",
    )
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            status = response.status
    except urllib.error.HTTPError as error:
        status = error.code
    except Exception as error:  # class name only; messages can embed the host
        print(f"UNREACHABLE: {type(error).__name__}")
        return 1
    print(f"REACHABLE: GET /auth/v1/health -> HTTP {status}")
    return 0 if 200 <= status < 300 else 1


if __name__ == "__main__":
    sys.exit(main())
