#!/usr/bin/env python3
import hashlib, json, os
FIX = os.path.expanduser("~/workspace/knowly-android-plan/phase0/fixtures")
ver = json.load(open(os.path.join(FIX,"verification-results.json")))
EXP = {
 "F-01-full-valid": ("A2","accept","Restore preview recomputed counts must equal manifest; semantic round-trip master candidate."),
 "F-02-signed-out-minimal": ("A2","accept","Empty signed-out library restores; owner empty; no account required."),
 "F-03-empty-library-progress": ("A2","accept","Empty library with progress: warn replaces library, progress/settings preserved."),
 "F-04-legacy-v1-raw-state": ("B","legacy-route","Web v2 parser refuses with v1 message; Android routes to legacy v1 import with preview (ruling D-v1)."),
 "F-05-corrupt-not-json": ("C","reject","Typed corrupt-file error; live library untouched. Intentionally invalid JSON."),
 "F-06-future-version": ("B","reject","Refuse newer bundle version; never half-apply."),
 "F-07-missing-version": ("B","reject","Refuse missing/non-numeric version."),
 "F-08-damaged-notes-envelope": ("B","reject","Refuse damaged envelope section."),
 "F-09-lying-manifest": ("B","accept-with-recomputed-preview","Web preview TRUSTS lying manifest (verified). Android must recompute counts/owner/byteSize from payload and flag mismatch."),
 "F-10-missing-manifest": ("B","accept-with-recomputed-preview","Web recomputes counts, appVersion unknown, byteSize=text length (verified). Android same, plus guard missing sub-arrays (web throws, see probes)."),
 "F-11-damaged-internals-manifest": ("B","quarantine-or-repair","Web parse ACCEPTS shallow (verified). Android: staged validation report; repair only by ruled tolerant mode, never crash/partial apply."),
 "F-12-potato-leak": ("B","accept-strip-device-local","Strip/ignore potatoMode in state and restore points on import; never adopt; exporter must omit it entirely."),
 "F-13-media-duplication": ("A2","accept","Top-level avatar/wallpaper win over settings copies (D-MEDIA ruling); media hash round-trips; notebook background preserved."),
 "F-14-large-500-cards": ("A2","accept","Starter large case (500 cards). Streaming parse; XL spec in report. Counts recomputed = 500."),
 "F-15-hostile": ("C","reject-or-sanitize","Web parse ACCEPTS shallow (verified). Android: no script/HTML execution, reject javascript:/html data URLs for media, duplicate-ID and unknown-type validation report, __proto__ inert."),
 "F-16-round-trip-master": ("A2","accept","Canonical semantic round-trip: export(reimport(F-16)) semantically equal except volatile manifest createdAt/byteSize."),
 "F-17-leniency-garbage-entries": ("C","quarantine-or-repair","Web parse ACCEPTS garbage entries (verified). F-17 ruling: match web repair vs tighten; Android must not crash or silently drop without report."),
}
entries = []
for name,(cls,android,note) in EXP.items():
    fn = name + ".json"; path = os.path.join(FIX,fn); data = open(path,"rb").read()
    try: json.loads(data); parses = True
    except Exception: parses = False
    web = ver["fixtures"].get(fn, {})
    entries.append({"id":name.split("-")[0]+"-"+name.split("-")[1],"file":fn,"class":cls,
      "sha256":hashlib.sha256(data).hexdigest(),"bytes":len(data),"jsonParses":parses,
      "webParseOk":web.get("ok"),"webError":web.get("error"),"webPreview":web.get("preview"),
      "androidExpected":android,"note":note})
manifest = {"schema":"knowly-android-fixture-manifest/v1",
  "provenance":{"sourceRepo":"FrxdWasHere/knowly","sourceCommit":"e12f1dcb55b5db10fb2dc82e4a006f632bce8afe",
    "webAppVersion":"5.3.0","bundleVersion":2,"stateVersion":9,"fixedClock":"2026-12-19T00:00:00.000Z",
    "generator":"generate_fixtures.py + generate_vectors.py (synthetic, deterministic, no real user data)",
    "privacyReview":"All names/content synthetic; media is a 1px transparent PNG data URL; no secrets/tokens/accounts.",
    "execution":"Modules answers/interactive/srs/gamification/backup-v2 copied byte-identical to exec sandbox; only storage deps stubbed; TZ=Asia/Manila bun run verify.ts"},
  "sharingDecision":"Canonical corpus copied into Android repo with this hash manifest; CI verifies SHA-256 before tests; no submodule (team/03 §15.3 recommendation, Fred ruling still open).",
  "fixtures":entries,
  "goldenVectors":{"file":"golden-vectors.json",
    "sha256":hashlib.sha256(open(os.path.join(FIX,"golden-vectors.json"),"rb").read()).hexdigest()},
  "verification":{"file":"verification-results.json","summary":ver["summary"]}}
open(os.path.join(FIX,"manifest.json"),"w").write(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n")
# expectations as standalone quick-read file
exp = {e["file"]:{"class":e["class"],"webParseOk":e["webParseOk"],"webError":e["webError"],
       "androidExpected":e["androidExpected"],"note":e["note"]} for e in entries}
open(os.path.join(FIX,"backup-expectations.json"),"w").write(json.dumps(exp,ensure_ascii=False,indent=2)+"\n")
print(len(entries), "fixtures;", sum(1 for e in entries if e["jsonParses"]), "parse as JSON (F-05 intentionally does not)")
for e in entries: print(e["file"], e["bytes"], e["sha256"][:12], "webOk=",e["webParseOk"])
