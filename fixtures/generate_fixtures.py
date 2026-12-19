#!/usr/bin/env python3
"""Synthetic Phase 0 fixture generator. No real user data. Deterministic."""
import copy, hashlib, json, os
OUT = os.path.expanduser("~/workspace/knowly-android-plan/phase0/fixtures")
os.makedirs(OUT, exist_ok=True)
NOW_MS = 1797638400000  # 2026-12-19T00:00:00.000Z
CREATED = "2026-12-19T00:00:00.000Z"
PNG_1PX = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="

def q(id_, type_, question, answer, difficulty="easy", **kw):
    d = {"id": id_, "type": type_, "question": question, "answer": answer, "difficulty": difficulty}
    d.update(kw); return d

QUESTIONS = [
    q("q-flash-1","flashcard","Ano ang kabisera ng Pilipinas?","Maynila",concept="Heograpiya"),
    q("q-mc-1","multiple-choice","Alin ang kemikal na simbolo ng tubig?","H2O",options=["CO2","H2O","O2","NaCl"],concept="Kimika",
      tutor={"whyCorrect":"Dalawang hydrogen at isang oxygen ang H2O.","whyWrong":[{"option":"CO2","why":"Carbon dioxide iyon."}]}),
    q("q-ms-1","multiple-select","Alin ang mga primaryang kulay?","",difficulty="medium",
      options=["Pula","Berde","Asul","Dilaw"],correctOptions=["Pula","Asul","Dilaw"],concept="Sining"),
    q("q-tf-1","true-false","Ang Araw ay isang bituin.","true",options=["true","false"],concept="Agham"),
    q("q-fill-1","fill-blank","Ang kabisera ng Pilipinas ay ___.","Maynila",concept="Heograpiya"),
    q("q-short-1","short-answer","Ipaliwanag ang photosynthesis sa isang pangungusap.","Ginagamit ng halaman ang sikat ng araw upang gumawa ng pagkain",difficulty="medium",concept="Biyolohiya"),
    q("q-order-1","ordering","Ayusin ang yugto ng tubig.","yelo | tubig | singaw",difficulty="medium",items=["yelo","tubig","singaw"],concept="Agham"),
    q("q-match-1","matching","Itugma ang simbolo sa elemento.","H => Hydrogen | O => Oxygen | Na => Sodium",difficulty="medium",
      pairs=[{"left":"H","right":"Hydrogen"},{"left":"O","right":"Oxygen"},{"left":"Na","right":"Sodium"}],concept="Kimika"),
    q("q-word-1","word-bank","Ang ___ ay kabisera ng ___ .","Maynila | Pilipinas",difficulty="medium",
      blanks=["Maynila","Pilipinas"],wordBank=["Maynila","Pilipinas","Cebu","Davao"],concept="Heograpiya"),
]

def settings(**over):
    s = {"displayName":"Synthetic Scholar","gradeLevel":"Grade 10","school":"","avatarEmoji":"S",
         "avatarImage":None,"focusSubjects":[],"studyReason":"","dailyGoal":20,"confirmBeforeExit":True,
         "colorTheme":"default","accent":"coral","wallpaper":None,"wallpaperOpacity":0.35,"wallpaperBlur":4,
         "fontScale":1,"density":"cozy","radius":1,"buttonSize":"default","animationSpeed":1,
         "theme":"light","showProgressBars":True,"sidebarCollapsed":False,"reducedMotion":False,
         "highContrast":False,"colorblindPalette":False,"focusIndicators":True,"timerMultiplier":1,
         "autoReveal":False,"shuffleStudy":False,"showHints":True,"showExplanations":True,
         "srs":{"learningStepMinutes":10,"easyBonus":1.25,"intervalModifier":1,"maxIntervalDays":365,"dailyNewCardCap":20},
         "xpEnabled":True,"achievementPopups":True,"developerMode":False,"hiddenWidgets":[],"launcherApps":[]}
    s.update(over); return s

def progress(**over):
    p = {"xp":355,"lifetimeXp":355,"totalAnswered":20,"totalCorrect":15,"totalIncorrect":4,"totalSkipped":1,
         "studyTimeMs":600000,"streak":3,"longestStreak":5,"lastStudyDay":"2026-12-19",
         "studyDays":{"2026-12-19":10},"nightOwl":False,"earlyBird":True,"unlockedAchievements":["first-deck"],
         "perfectQuizzes":1,"quizzesCompleted":2,"bestAccuracy":90,"bestCombo":6,
         "conceptStats":{"Kimika":{"correct":4,"total":5}}}
    p.update(over); return p

def deck(questions=None, **over):
    d = {"id":"deck-synthetic-1","title":"Synthetic Agham at Heograpiya","subject":"Science",
         "description":"Synthetic fixture deck. No real user data.","color":"var(--deck-1)","tags":["synthetic"],
         "createdAt":NOW_MS,"favorite":True,"questions":questions if questions is not None else copy.deepcopy(QUESTIONS),
         "masteredIds":["q-mc-1"],"bookmarks":["q-short-1"],"notes":{"q-mc-1":"Synthetic note"},
         "srs":{"q-mc-1":{"ease":2.5,"interval":3,"due":NOW_MS+3*86400000,"reps":2,"lapses":0,"lastReviewed":NOW_MS,"streak":2}},
         "suspended":["q-flash-1"]}
    d.update(over); return d

def state(decks=None, **over):
    s = {"version":9,"onboardingComplete":True,"decks":decks if decks is not None else [deck()],
         "courses":[{"id":"course-synthetic-1","title":"Synthetic Course","subject":"Science","description":"Synthetic","color":"var(--deck-2)","lessons":[]}],
         "courseProgress":{},"modules":[{"id":"module-synthetic-1","title":"Synthetic Module","subject":"Science","blocks":[]}],
         "moduleProgress":{},"cheatSheets":[],"settings":settings(),"progress":progress(),
         "history":[{"id":"session-synthetic-1","deckId":"deck-synthetic-1","mode":"study","answered":10,"correct":8,"skipped":1,"durationMs":300000,"xpEarned":80,"percentage":80,"createdAt":NOW_MS}],
         "leagueXpByWeek":{"2026-12-14":80},"results":[],"savedQuizSessions":[],"templates":[],"journal":[],
         "timetable":[],"labels":[],"papers":[],"readingHighlights":[]}
    s.update(over); return s

def notebook():
    return {"notebooks":[{"id":"nb-synthetic-1","title":"Synthetic Notebook","subject":"Science","color":"var(--deck-3)",
            "emoji":"N","tags":["synthetic"],"favorite":False,"createdAt":NOW_MS,"updatedAt":NOW_MS,
            "lastOpenedAt":NOW_MS,"pageIds":["pg-synthetic-1"],"bookmarkedPageIds":[],"defaultTemplate":"blank",
            "width":794,"height":1123,"sections":[{"id":"sec-1","title":"Default"}]}],
            "pages":[{"id":"pg-synthetic-1","notebookId":"nb-synthetic-1","template":"blank","width":794,"height":1123,
                      "elements":[],"sectionId":"sec-1","searchText":"synthetic page","createdAt":NOW_MS,"updatedAt":NOW_MS}]}

def local_content(restore_state=None):
    return {"restorePoints":[{"id":"rp-synthetic-1","label":"Synthetic restore point","createdAt":NOW_MS,
            "deckCount":1,"cardCount":9,"data":restore_state if restore_state is not None else state()}],
            "modulePrintPages":{"module-synthetic-1":["synthetic-print-page-1"]}}

def counts(st, notes, lc):
    return {"decks":len(st.get("decks",[])) if isinstance(st.get("decks"),list) else 0,
            "cards":sum(len(d.get("questions",[])) for d in st.get("decks",[]) if isinstance(d,dict) and isinstance(d.get("questions"),list)),
            "courses":len(st.get("courses",[])) if isinstance(st.get("courses"),list) else 0,
            "modules":len(st.get("modules",[])) if isinstance(st.get("modules"),list) else 0,
            "sessions":len(st.get("history",[])) if isinstance(st.get("history"),list) else 0,
            "notebooks":len(notes.get("notebooks",[])) if isinstance(notes.get("notebooks"),list) else 0,
            "notebookPages":len(notes.get("pages",[])) if isinstance(notes.get("pages"),list) else 0,
            "restorePoints":len(lc.get("restorePoints",[])) if isinstance(lc.get("restorePoints"),list) else 0,
            "modulePrintPages":len(lc.get("modulePrintPages",{})) if isinstance(lc.get("modulePrintPages"),dict) else 0}

def bundle(st=None, notes=None, lc=None, avatar=None, wallpaper=None, manifest_over=None, drop_manifest=False):
    st = st if st is not None else state(); notes = notes if notes is not None else notebook()
    lc = lc if lc is not None else local_content()
    b = {"kind":"knowly-backup","version":2,
         "manifest":{"version":2,"appVersion":"5.3.0","createdAt":CREATED,
                     "owner":(st.get("settings") or {}).get("displayName","") if isinstance(st,dict) else "",
                     "counts":counts(st,notes,lc),"byteSize":0},
         "state":st,"notes":notes,"localContent":lc,"avatar":avatar,"wallpaper":wallpaper}
    # Web buildBackupBundle exactly: byteSize = UTF-8 length of COMPACT
    # JSON.stringify(bundle) computed while byteSize is still 0, so it
    # undercounts the final compact form by (digits-1); settings UI then
    # writes pretty JSON, so byteSize != actual file size either (D-BYTESIZE).
    b["manifest"]["byteSize"] = len(json.dumps(b,ensure_ascii=False,separators=(",",":")).encode())
    if manifest_over: b["manifest"].update(manifest_over)
    if drop_manifest: del b["manifest"]
    return b

fixtures = {}
# F-01 full valid trimmed
fixtures["F-01-full-valid"] = bundle(avatar=PNG_1PX, wallpaper=PNG_1PX)
# F-02 signed-out minimal valid (no owner, empty everything)
empty_state = state(decks=[], courses=[], modules=[], history=[], settings=settings(displayName=""),
                    progress=progress(xp=0,lifetimeXp=0,totalAnswered=0,totalCorrect=0,totalIncorrect=0,totalSkipped=0,streak=0,longestStreak=0,lastStudyDay=None,studyDays={},unlockedAchievements=[]),
                    leagueXpByWeek={})
fixtures["F-02-signed-out-minimal"] = bundle(empty_state, {"notebooks":[],"pages":[]}, {"restorePoints":[],"modulePrintPages":{}})
# F-03 empty library but progress/settings preserved
fixtures["F-03-empty-library-progress"] = bundle(state(decks=[], courses=[], modules=[]), {"notebooks":[],"pages":[]}, {"restorePoints":[],"modulePrintPages":{}})
# F-04 legacy v1 raw state
fixtures["F-04-legacy-v1-raw-state"] = state()
# F-05 corrupt: written as raw invalid text below
# F-06 future version
b = bundle(); b["version"] = 3; b["manifest"]["version"] = 3; fixtures["F-06-future-version"] = b
# F-07 missing version
b = bundle(); del b["version"]; fixtures["F-07-missing-version"] = b
# F-08 damaged envelope: notes.notebooks not array
b = bundle(); b["notes"] = {"notebooks":"nope","pages":[]}; fixtures["F-08-damaged-notes-envelope"] = b
# F-09 lying manifest
fixtures["F-09-lying-manifest"] = bundle(manifest_over={"owner":"Not The Owner","appVersion":"9.9.9","byteSize":1,
    "counts":{"decks":999,"cards":9999,"courses":99,"modules":99,"sessions":99,"notebooks":99,"notebookPages":99,"restorePoints":99,"modulePrintPages":99}})
# F-10 missing manifest (parser recomputes counts; byteSize = text length)
fixtures["F-10-missing-manifest"] = bundle(drop_manifest=True)
# F-11 damaged internals, manifest present (web parse is shallow)
st = state(); st["decks"][0]["questions"] = [None, {"id":"q-broken"}, "garbage"]
st["courses"] = "not-an-array"; st["history"] = None
fixtures["F-11-damaged-internals-manifest"] = bundle(st)
# F-12 Potato leak: device-local value present in state + restore point
st = state(settings=settings(potatoMode=True))
rp_state = state(settings=settings(potatoMode=True))
fixtures["F-12-potato-leak"] = bundle(st, lc=local_content(rp_state))
# F-13 media duplication: top-level avatar/wallpaper + settings copies + notebook background
st = state(settings=settings(avatarImage=PNG_1PX, wallpaper=PNG_1PX))
notes = notebook(); notes["pages"][0]["background"] = PNG_1PX
fixtures["F-13-media-duplication"] = bundle(st, notes, avatar=PNG_1PX, wallpaper=PNG_1PX)
# F-14 large: 500 synthetic questions, 1 deck (starter-scale; spec defines XL generation)
large_qs = [q(f"q-large-{i:04d}","multiple-choice",f"Synthetic large question {i}: alin ang tama?",
              f"Tama {i}", options=[f"Tama {i}",f"Mali A {i}",f"Mali B {i}",f"Mali C {i}"], concept="Synthetic large")
            for i in range(500)]
fixtures["F-14-large-500-cards"] = bundle(state(decks=[deck(large_qs, masteredIds=[],bookmarks=[],notes={},srs={},suspended=[])]))
# F-15 hostile: proto key, script text, javascript: media, duplicate ids, unknown enum/field, nulls
st = state(); st["__proto__"] = {"polluted": True}
st["decks"][0]["questions"] = [
    q("q-dup","multiple-choice","<script>alert('synthetic')</script> Alin?","<img src=x onerror=alert(1)>",
      options=["<img src=x onerror=alert(1)>","B"], explanation="javascript:alert(1)"),
    q("q-dup","unknown-future-type","Synthetic unknown type","x"),
    q("q-nulls","short-answer","Synthetic nulls","sagot",concept=None,hint=None,tutor=None),
]
st["decks"][0]["unknownFutureField"] = {"nested":[1,2,3]}
fixtures["F-15-hostile"] = bundle(st, avatar="javascript:alert(1)", wallpaper="data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==")
# F-16 round-trip master = F-01 content with learning path + distinct markers
st = state(); st["decks"][0]["learningPath"] = {"id":"path-synthetic-1","deckId":"deck-synthetic-1","title":"Synthetic Path",
    "source":"manual","stages":[],"createdAt":NOW_MS,"updatedAt":NOW_MS,"totalMasteryPct":0,"conceptsCovered":[],"estimatedMinutes":30,"reinforcementQuestionIds":[]}
fixtures["F-16-round-trip-master"] = bundle(st, avatar=PNG_1PX, wallpaper=None)
# F-17 leniency: garbage entries inside notes/localContent, manifest present
b = bundle(); b["notes"] = {"notebooks":[None,42,{"id":"nb-partial"}],"pages":["garbage",None]}
b["localContent"] = {"restorePoints":[None,{"id":"rp-partial"}],"modulePrintPages":{"m1":"not-an-array"}}
fixtures["F-17-leniency-garbage-entries"] = b

written = {}
for name, obj in fixtures.items():
    path = os.path.join(OUT, name + ".json")
    text = json.dumps(obj, ensure_ascii=False, indent=2) + "\n"
    open(path,"w",encoding="utf-8").write(text)
    written[name] = path
# F-05 corrupt raw text (intentionally NOT valid JSON)
p = os.path.join(OUT, "F-05-corrupt-not-json.json")
open(p,"w",encoding="utf-8").write('{"kind":"knowly-backup","version":2,"state":{"decks":[TRUNCATED')
written["F-05-corrupt-not-json"] = p
print("\n".join(sorted(written)))
