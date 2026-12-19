import { readFileSync, readdirSync, writeFileSync } from "node:fs";
import { checkAnswer, similarity, shuffleArray, dayKey } from "./src/lib/answers";
import { previewInterval, schedule, gradeFromOutcome, clampSrsConfig, cardStage, isDue } from "./src/lib/srs";
import { xpForAnswer, xpForReviewGrade, levelFromXp, comboMultiplier } from "./src/lib/gamification";
import { parseBackupBundle, buildBackupBundle, describeBackupPreview } from "./src/lib/backup-v2";

const FIX = `${process.env.HOME}/workspace/knowly-android-plan/phase0/fixtures`;
const eq = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);
const results: Record<string, unknown> = { executedWith: "bun run verify.ts (exec copy; modules byte-identical to pinned web, storage deps stubbed)", fixtures: {}, vectors: {} };
let pass = 0, fail = 0; const failures: string[] = [];
const check = (id: string, ok: boolean, detail?: unknown) => { ok ? pass++ : (fail++, failures.push(`${id}: ${JSON.stringify(detail)}`)); return ok; };

// --- backup fixtures through real parseBackupBundle ---
for (const f of readdirSync(FIX).filter((x) => /^F-\d\d-.*\.json$/.test(x)).sort()) {
  const text = readFileSync(`${FIX}/${f}`, "utf8");
  let parsed: ReturnType<typeof parseBackupBundle> | { threw: string };
  try { parsed = parseBackupBundle(text); } catch (e) { parsed = { threw: String(e) }; }
  (results.fixtures as Record<string, unknown>)[f] = "threw" in parsed ? parsed
    : parsed.ok ? { ok: true, preview: parsed.preview, describe: describeBackupPreview(parsed.preview) }
    : { ok: false, error: parsed.error };
}
// round-trip: rebuild F-01/F-16 parts through real buildBackupBundle, re-parse
for (const name of ["F-01-full-valid.json", "F-16-round-trip-master.json", "F-12-potato-leak.json"]) {
  const bundle = JSON.parse(readFileSync(`${FIX}/${name}`, "utf8"));
  const rebuilt = buildBackupBundle({ state: bundle.state, notes: bundle.notes, localContent: bundle.localContent,
    avatar: bundle.avatar, wallpaper: bundle.wallpaper, appVersion: "5.3.0" });
  const reparsed = parseBackupBundle(JSON.stringify(rebuilt));
  const compact = new TextEncoder().encode(JSON.stringify(rebuilt)).length;
  const pretty = new TextEncoder().encode(JSON.stringify(rebuilt, null, 2)).length;
  (results.fixtures as Record<string, unknown>)[`${name}::rebuild`] = {
    reparsedOk: reparsed.ok, manifestCounts: rebuilt.manifest.counts, fixtureCounts: bundle.manifest.counts,
    countsMatch: eq(rebuilt.manifest.counts, bundle.manifest.counts),
    manifestByteSize: rebuilt.manifest.byteSize, compactBytes: compact, prettyBytes: pretty,
    byteSizeEqualsCompact: rebuilt.manifest.byteSize === compact, byteSizeEqualsPrettyFile: rebuilt.manifest.byteSize === pretty,
    potatoInRebuiltBundle: JSON.stringify(rebuilt).includes('"potatoMode":true'),
  };
  check(`${name} rebuild counts`, eq(rebuilt.manifest.counts, bundle.manifest.counts));
  check(`${name} reparse`, reparsed.ok);
}
// extra parser probes (not fixture files)
const probes: Record<string, string> = {
  "array-root": "[]", "null-root": "null", "unknown-kind-no-decks": '{"kind":"other"}',
  "version-string": '{"kind":"knowly-backup","version":"2","state":{"decks":[]},"notes":{"notebooks":[],"pages":[]},"localContent":{"restorePoints":[],"modulePrintPages":{}}}',
  "version-1-envelope": '{"kind":"knowly-backup","version":1,"state":{"decks":[],"courses":[],"modules":[],"history":[]},"notes":{"notebooks":[],"pages":[]},"localContent":{"restorePoints":[],"modulePrintPages":{}}}',
  "version-2.5": '{"kind":"knowly-backup","version":2.5,"state":{"decks":[]},"notes":{"notebooks":[],"pages":[]},"localContent":{"restorePoints":[],"modulePrintPages":{}}}',
  "missing-manifest-missing-courses": '{"kind":"knowly-backup","version":2,"state":{"decks":[]},"notes":{"notebooks":[],"pages":[]},"localContent":{"restorePoints":[],"modulePrintPages":{}}}',
  "manifest-counts-partial": '{"kind":"knowly-backup","version":2,"manifest":{"counts":{"decks":5}},"state":{"decks":[]},"notes":{"notebooks":[],"pages":[]},"localContent":{"restorePoints":[],"modulePrintPages":{}}}',
};
results.parserProbes = Object.fromEntries(Object.entries(probes).map(([k, v]) => {
  try { const r = parseBackupBundle(v); return [k, r.ok ? { ok: true, preview: r.preview } : { ok: false, error: r.error }]; }
  catch (e) { return [k, { threw: String(e) }]; }
}));

// --- golden vectors through real functions ---
const V = JSON.parse(readFileSync(`${FIX}/golden-vectors.json`, "utf8"));
for (const g of V.grading) check(g.id, checkAnswer(g.question, g.given) === g.expectedCorrect, checkAnswer(g.question, g.given));
for (const s of V.similarity) check(s.id, Math.abs(similarity(s.a, s.b) - s.expected) < 1e-9, similarity(s.a, s.b));
for (const s of V.srs) {
  check(`${s.id}-preview`, previewInterval(s.card ?? undefined, s.grade, s.config ?? undefined) === s.expectedPreviewInterval,
    previewInterval(s.card ?? undefined, s.grade, s.config ?? undefined));
  check(`${s.id}-schedule`, eq(schedule(s.card ?? undefined, s.grade, s.now, s.config ?? undefined), s.expectedCard),
    schedule(s.card ?? undefined, s.grade, s.now, s.config ?? undefined));
}
for (const g of V.gradeFromOutcome) check(g.id, gradeFromOutcome(g.outcome, g.timeMs ?? undefined, g.options) === g.expected,
  gradeFromOutcome(g.outcome, g.timeMs ?? undefined, g.options));
for (const x of V.xpForAnswer) check(x.id, xpForAnswer(x.record, x.combo) === x.expected, xpForAnswer(x.record, x.combo));
for (const x of V.xpForReviewGrade) check(x.id, xpForReviewGrade(x.grade, x.record) === x.expected, xpForReviewGrade(x.grade, x.record));
for (const l of V.levelFromXp) { const got = levelFromXp(l.xp);
  check(l.id, got.level === l.expected.level && got.intoLevel === l.expected.intoLevel && got.needed === l.expected.needed, got); }
results.vectors = { grading: V.grading.length, similarity: V.similarity.length, srs: V.srs.length,
  gradeFromOutcome: V.gradeFromOutcome.length, xp: V.xpForAnswer.length + V.xpForReviewGrade.length, levels: V.levelFromXp.length };
// auxiliary executed facts
let permOk = true; const input = ["a","b","c","d","e"];
for (let i = 0; i < 1000; i++) { const s = shuffleArray(input); if (eq([...s].sort(), [...input].sort()) === false) permOk = false; }
results.auxiliary = {
  webShufflePermutation1000: permOk, webShuffleSeeded: false,
  clampSrsConfigAllBad: clampSrsConfig({ learningStepMinutes: 0, easyBonus: 99, intervalModifier: 0, maxIntervalDays: 0, dailyNewCardCap: 3.9 } as never),
  cardStages: [undefined, { reps: 1, interval: 0 }, { reps: 1, interval: 1 }, { reps: 1, interval: 20 }, { reps: 1, interval: 21 }]
    .map((c) => cardStage(c as never)),
  isDueEqualNow: isDue({ due: 1000 } as never, 1000), isDueFuture: isDue({ due: 1001 } as never, 1000),
  comboMultipliers: [0,2,3,5,10,15].map(comboMultiplier),
  dayKeyAtFixedNow: dayKey(V.fixedNowMs), processTZ: Intl.DateTimeFormat().resolvedOptions().timeZone,
};
results.summary = { pass, fail, failures };
writeFileSync(`${FIX}/verification-results.json`, JSON.stringify(results, null, 2) + "\n");
console.log(JSON.stringify(results.summary, null, 2));
console.log(JSON.stringify(results.fixtures, null, 1).slice(0, 4000));
console.log("PROBES", JSON.stringify(results.parserProbes, null, 1));
console.log("AUX", JSON.stringify(results.auxiliary, null, 1));
