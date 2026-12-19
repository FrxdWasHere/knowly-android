#!/usr/bin/env python3
import json, math, os
OUT = os.path.expanduser("~/workspace/knowly-android-plan/phase0/fixtures")
NOW = 1797638400000; DAY = 86400000
def js_round(x): return math.floor(x + 0.5)

grading = []
def G(id_, q, given, expected, note=""):
    grading.append({"id":id_,"question":q,"given":given,"expectedCorrect":expected,"note":note})
def Q(type_, answer, **kw):
    d={"id":"q-vector","type":type_,"question":"Synthetic vector","answer":answer,"difficulty":"easy"}; d.update(kw); return d

# flashcard: checkAnswer always false (self-graded)
G("G-FLASH-01",Q("flashcard","Maynila"),"Maynila",False,"flashcard never auto-passed by typed answer")
G("G-FLASH-02",Q("flashcard","Maynila"),"",False)
# MC: normalize lower/trim/strip .,;:!?"'`/collapse ws; diacritics & hyphen kept
G("G-MC-01",Q("multiple-choice","H2O",options=["H2O","CO2"]),"  h2o. ",True,"case+trim+period stripped")
G("G-MC-02",Q("multiple-choice","José Rizal",options=["José Rizal","Jose Rizal"]),"Jose Rizal",False,"diacritic NOT stripped")
G("G-MC-03",Q("multiple-choice","well-known",options=["well-known","well known"]),"well known",False,"hyphen kept")
G("G-MC-04",Q("multiple-choice","CO2",options=["H2O","CO2"]),"H2O",False)
G("G-MC-05",Q("multiple-choice","H2O",options=["H2O","CO2"]),"",False,"empty given")
G("G-MC-06",Q("multiple-choice","Ang  Tubig",options=["Ang  Tubig"]),"ang tubig!",True,"internal ws collapsed, ! stripped")
# TF
G("G-TF-01",Q("true-false","true",options=["true","false"]),"True",True)
G("G-TF-02",Q("true-false","true",options=["true","false"]),"false",False)
G("G-TF-03",Q("true-false","false",options=["true","false"])," FALSE. ",True)
# fill-blank: exact normalized OR token similarity >=0.8
G("G-FILL-01",Q("fill-blank","Maynila"),"maynila",True)
G("G-FILL-02",Q("fill-blank","sikat ng araw tubig halaman"),"sikat ng araw tubig",True,"similarity 4/5=0.8 boundary")
G("G-FILL-03",Q("fill-blank","sikat ng araw tubig"),"sikat ng araw",False,"similarity 3/4=0.75 <0.8")
G("G-FILL-04",Q("fill-blank","H2O"),"h2o?",True,"? stripped")
G("G-FILL-05",Q("fill-blank","ñandú"),"nandu",False,"diacritics kept")
# short-answer similarity >=0.55
G("G-SHORT-01",Q("short-answer","ginagamit ng halaman ang sikat ng araw"),"ginagamit ng halaman ang araw",True,"5/7=0.714")
G("G-SHORT-02",Q("short-answer","a b c d e f g h i j k"),"a b c d e f",False,"6/11=0.545 <0.55")
G("G-SHORT-03",Q("short-answer","a b c d e f g h i j"),"a b c d e f",True,"6/10=0.6; also test exact 0.55 in similarity vectors")
G("G-SHORT-04",Q("short-answer","Ang tubig ay mahalaga."),"ang tubig ay mahalaga",True,"punctuation stripped")
G("G-SHORT-05",Q("short-answer","photosynthesis"),"photo synthesis",False,"token split changes tokens; similarity 0")
# MS interactive: exact set, norm lower/trim/collapse only (punctuation kept), dup reject
ms = Q("multiple-select","",options=["Pula","Asul","Dilaw","Berde"],correctOptions=["Pula","Asul","Dilaw"])
G("G-MS-01",ms,'["Dilaw","Pula","Asul"]',True,"order-independent")
G("G-MS-02",ms,'["Pula","Asul"]',False,"subset: no partial correctness")
G("G-MS-03",ms,'["Pula","Asul","Dilaw","Berde"]',False,"superset")
G("G-MS-04",ms,'[" pula ","ASUL","Dilaw"]',True,"case/trim norm")
G("G-MS-05",ms,'["Pula.","Asul","Dilaw"]',False,"interactive norm keeps period")
G("G-MS-06",ms,'["Pula","Pula","Asul"]',False,"duplicate selected rejected")
G("G-MS-07",ms,'not json',False,"unparseable given -> []")
G("G-MS-08",ms,'[]',False,"empty")
# ordering sequence norm punctuation kept
od = Q("ordering","yelo | tubig | singaw",items=["yelo","tubig","singaw"])
G("G-ORD-01",od,"yelo | tubig | singaw",True)
G("G-ORD-02",od,"tubig | yelo | singaw",False,"adjacent swap incorrect (binary)")
G("G-ORD-03",od," YELO | Tubig | singaw ",True,"case/trim per item")
G("G-ORD-04",od,"yelo | tubig",False,"incomplete")
G("G-ORD-05",od,"singaw | tubig | yelo",False,"reversed")
# matching order-independent, wrong/incomplete/extra reject
ma = Q("matching","H => Hydrogen | O => Oxygen",pairs=[{"left":"H","right":"Hydrogen"},{"left":"O","right":"Oxygen"}])
G("G-MATCH-01",ma,"O => Oxygen | H => Hydrogen",True,"pair order independent")
G("G-MATCH-02",ma,"H => Oxygen | O => Hydrogen",False,"swapped")
G("G-MATCH-03",ma,"H => Hydrogen",False,"incomplete")
G("G-MATCH-04",ma,"h => hydrogen | o => oxygen",True,"case norm")
G("G-MATCH-05",ma,"H => Hydrogen | O => Oxygen | Na => Sodium",False,"extra pair")
# word-bank sequence
wb = Q("word-bank","Maynila | Pilipinas",question="Ang ___ ay kabisera ng ___.",blanks=["Maynila","Pilipinas"],wordBank=["Maynila","Pilipinas","Cebu"])
G("G-WB-01",wb,"Maynila | Pilipinas",True)
G("G-WB-02",wb,"Pilipinas | Maynila",False,"swapped blanks")
G("G-WB-03",wb,"maynila | pilipinas",True,"case norm")
G("G-WB-04",wb,"Maynila | Cebu",False,"distractor used")
G("G-WB-05",wb,"Maynila",False,"incomplete")

similarity = [
 {"id":"SIM-01","a":"a b c d e f g h i j k l m n o p q r s t","b":"a b c d e f g h i j k","expected":0.55,"note":"11/20 exact short-answer threshold"},
 {"id":"SIM-02","a":"","b":"tubig","expected":0},
 {"id":"SIM-03","a":"tubig tubig tubig","b":"tubig","expected":1,"note":"token SET: duplicates collapse"},
 {"id":"SIM-04","a":"Ang Tubig!","b":"ang tubig","expected":1},
]

def clamp_ease(e): return min(3, max(1.3, round(e+1e-9,2)))
def preview(card, grade, cfg=None):
    cfg = cfg or {}
    mod = min(2,max(0.5,cfg.get("intervalModifier",1)))
    easy_bonus = min(1.6,max(1,cfg.get("easyBonus",1.25)))
    maxd = min(730,max(30,cfg.get("maxIntervalDays",365)))
    c = card or {"ease":2.5,"interval":0,"due":NOW,"reps":0,"lapses":0,"lastReviewed":0,"streak":0}
    clamp = lambda d: min(maxd, max(0,d))
    if grade=="again": return 0
    if grade=="hard": return clamp(1 if c["reps"]==0 else max(1, js_round(c["interval"]*1.2*mod)))
    if grade=="good":
        if c["reps"]==0: return clamp(1)
        if c["interval"]<=1: return clamp(3)
        return clamp(max(1, js_round(c["interval"]*c["ease"]*mod)))
    if c["reps"]==0: return clamp(3)
    if c["interval"]<=1: return clamp(5)
    return clamp(max(2, js_round(c["interval"]*c["ease"]*easy_bonus*mod)))
def schedule(card, grade, now=NOW, cfg=None):
    cfg = cfg or {}
    step = min(60,max(1,cfg.get("learningStepMinutes",10)))
    c = card or {"ease":2.5,"interval":0,"due":now,"reps":0,"lapses":0,"lastReviewed":0,"streak":0}
    interval = preview(c,grade,cfg)
    delta = {"again":-0.2,"hard":-0.15,"good":0,"easy":0.12}[grade]
    return {"ease":clamp_ease(c["ease"]+delta),"interval":interval,
            "due":now+step*60000 if grade=="again" else now+interval*DAY,
            "reps":c["reps"]+1,"lapses":c["lapses"]+(1 if grade=="again" else 0),
            "lastReviewed":now,"streak":0 if grade=="again" else c["streak"]+1}

new = None
young = {"ease":2.5,"interval":1,"due":NOW,"reps":1,"lapses":0,"lastReviewed":NOW-DAY,"streak":1}
mature = {"ease":2.5,"interval":10,"due":NOW,"reps":5,"lapses":1,"lastReviewed":NOW-10*DAY,"streak":3}
srs = []
for name,card in [("new",new),("young-interval1",young),("mature-interval10",mature)]:
    for grade in ["again","hard","good","easy"]:
        srs.append({"id":f"SRS-{name}-{grade}","card":card,"grade":grade,"now":NOW,"config":None,
                    "expectedPreviewInterval":preview(card,grade),"expectedCard":schedule(card,grade)})
srs += [
 {"id":"SRS-ease-floor","card":{**mature,"ease":1.35},"grade":"again","now":NOW,"config":None,
  "expectedPreviewInterval":0,"expectedCard":schedule({**mature,"ease":1.35},"again")},
 {"id":"SRS-ease-ceiling","card":{**mature,"ease":2.95},"grade":"easy","now":NOW,"config":None,
  "expectedPreviewInterval":preview({**mature,"ease":2.95},"easy"),"expectedCard":schedule({**mature,"ease":2.95},"easy")},
 {"id":"SRS-config-clamp-low","card":mature,"grade":"good","now":NOW,
  "config":{"intervalModifier":0,"maxIntervalDays":0,"learningStepMinutes":0,"easyBonus":0,"dailyNewCardCap":-5},
  "expectedPreviewInterval":preview(mature,"good",{"intervalModifier":0,"maxIntervalDays":0}),
  "expectedCard":schedule(mature,"good",NOW,{"intervalModifier":0,"maxIntervalDays":0,"learningStepMinutes":0}),
  "note":"clamps: modifier 0->0.5, maxDays 0->30, step 0->1"},
 {"id":"SRS-config-clamp-high","card":mature,"grade":"easy","now":NOW,
  "config":{"intervalModifier":99,"maxIntervalDays":9999,"learningStepMinutes":999,"easyBonus":99,"dailyNewCardCap":999},
  "expectedPreviewInterval":preview(mature,"easy",{"intervalModifier":99,"maxIntervalDays":9999,"easyBonus":99}),
  "expectedCard":schedule(mature,"easy",NOW,{"intervalModifier":99,"maxIntervalDays":9999,"easyBonus":99}),
  "note":"clamps: modifier->2, maxDays->730, easyBonus->1.6"},
 {"id":"SRS-max-interval-cap","card":{**mature,"interval":300},"grade":"good","now":NOW,"config":None,
  "expectedPreviewInterval":365,"expectedCard":schedule({**mature,"interval":300},"good")},
]
grade_from_outcome = [
 {"id":"GFO-01","outcome":"skip","timeMs":100,"options":{"type":"flashcard"},"expected":None},
 {"id":"GFO-02","outcome":"incorrect","timeMs":100,"options":{"type":"flashcard"},"expected":"again"},
 {"id":"GFO-03","outcome":"correct","timeMs":5999,"options":{"type":"flashcard"},"expected":"easy","note":"<6000 boundary"},
 {"id":"GFO-04","outcome":"correct","timeMs":6000,"options":{"type":"flashcard"},"expected":"good","note":"6000 not <6000"},
 {"id":"GFO-05","outcome":"correct","timeMs":100,"options":{"type":"multiple-choice"},"expected":"good","note":"fast MC never easy"},
 {"id":"GFO-06","outcome":"correct","timeMs":100,"options":{"type":"short-answer","hintUsed":True},"expected":"good","note":"hint blocks easy"},
 {"id":"GFO-07","outcome":"correct","timeMs":100,"options":{"type":"short-answer"},"expected":"easy"},
 {"id":"GFO-08","outcome":"correct","timeMs":None,"options":{},"expected":"good"},
]

def xp(difficulty, combo, correct=True, skipped=False):
    if skipped or not correct: return 0
    base = 2+8; bonus = {"hard":4,"medium":2}.get(difficulty,0)
    mult = 3 if combo>=15 else 2.5 if combo>=10 else 2 if combo>=5 else 1.5 if combo>=3 else 1
    return js_round((base+bonus)*mult)
xp_vectors = []
for diff in ["easy","medium","hard"]:
    for combo in [0,2,3,4,5,9,10,14,15,30]:
        xp_vectors.append({"id":f"XP-{diff}-combo{combo}","record":{"correct":True,"skipped":False,"difficulty":diff},
                           "combo":combo,"expected":xp(diff,combo)})
xp_vectors += [
 {"id":"XP-wrong","record":{"correct":False,"skipped":False,"difficulty":"hard"},"combo":15,"expected":0},
 {"id":"XP-skipped","record":{"correct":True,"skipped":True,"difficulty":"hard"},"combo":15,"expected":0},
]
review_xp = [{"id":f"XP-review-{g}-{d}","grade":g,"record":{"correct":g!="again","skipped":False,"difficulty":d},
              "expected":0 if g=="again" else (js_round(xp(d,0)/2) if g=="hard" else xp(d,0)+(2 if g=="easy" else 0))}
             for g in ["again","hard","good","easy"] for d in ["easy","hard"]]
def level(x):
    lvl, req, rem = 1, 100, x
    while rem >= req:
        rem -= req; lvl += 1; req = js_round(100*(lvl**1.35))
    return {"level":lvl,"intoLevel":rem,"needed":req,"pct":rem/req*100}
levels = [{"id":f"LEVEL-{x}","xp":x,"expected":level(x)} for x in [0,99,100,101,354,355,356,1000]]

streak = [
 {"id":"STREAK-same-day","lastStudyDay":"2026-12-19","today":"2026-12-19","streakBefore":3,"expectedStreak":3,"status":"CODE-READ-UNVERIFIED-EXECUTION"},
 {"id":"STREAK-yesterday","lastStudyDay":"2026-12-18","today":"2026-12-19","streakBefore":3,"expectedStreak":4,"status":"CODE-READ-UNVERIFIED-EXECUTION"},
 {"id":"STREAK-gap","lastStudyDay":"2026-12-17","today":"2026-12-19","streakBefore":3,"expectedStreak":1,"status":"CODE-READ-UNVERIFIED-EXECUTION"},
 {"id":"STREAK-first-ever","lastStudyDay":None,"today":"2026-12-19","streakBefore":0,"expectedStreak":1,"status":"CODE-READ-UNVERIFIED-EXECUTION"},
 {"id":"STREAK-future-last-day","lastStudyDay":"2026-12-20","today":"2026-12-19","streakBefore":3,"expectedStreak":1,"status":"CODE-READ-UNVERIFIED-EXECUTION","note":"clock rollback resets to 1 by formula"},
]

def mulberry32(seed):
    a = seed & 0xFFFFFFFF
    while True:
        a = (a + 0x6D2B79F5) & 0xFFFFFFFF
        t = a
        t = ((t ^ (t >> 15)) * (t | 1)) & 0xFFFFFFFF
        t ^= (t + (((t ^ (t >> 7)) * (t | 61)) & 0xFFFFFFFF)) & 0xFFFFFFFF
        yield ((t ^ (t >> 14)) & 0xFFFFFFFF) / 4294967296
def seeded_shuffle(items, seed):
    arr = list(items); rnd = mulberry32(seed)
    for i in range(len(arr)-1,0,-1):
        j = int(next(rnd)*(i+1)); arr[i],arr[j] = arr[j],arr[i]
    return arr
shuffle = [{"id":f"SHUFFLE-seed{seed}-n{n}","items":[f"item-{i}" for i in range(n)],"seed":seed,
            "expected":seeded_shuffle([f"item-{i}" for i in range(n)],seed),
            "status":"ANDROID-PROPOSED mulberry32+Fisher-Yates; web shuffleArray is unseeded Math.random"}
           for seed in [0,1,42,20261219] for n in [2,4,9]]

partial = [
 {"id":"PART-MS-subset","type":"multiple-select","given":["Pula","Asul"],"correct":["Pula","Asul","Dilaw"],
  "webCorrect":False,"proposedScoreFraction":round(2/3,6),"status":"PROPOSED-NEEDS-FRED-RULING"},
 {"id":"PART-MS-superset","type":"multiple-select","given":["Pula","Asul","Dilaw","Berde"],"correct":["Pula","Asul","Dilaw"],
  "webCorrect":False,"proposedScoreFraction":round(max(0,(3-1)/3),6),"status":"PROPOSED-NEEDS-FRED-RULING",
  "note":"proposed formula max(0,(hits-extras)/totalCorrect)"},
 {"id":"PART-MS-empty","type":"multiple-select","given":[],"correct":["Pula"],"webCorrect":False,"proposedScoreFraction":0,"status":"PROPOSED-NEEDS-FRED-RULING"},
 {"id":"PART-ORD-adjacent-swap","type":"ordering","given":["tubig","yelo","singaw"],"correct":["yelo","tubig","singaw"],
  "webCorrect":False,"proposedScoreFraction":round(2/3,6),"status":"PROPOSED-NEEDS-FRED-RULING",
  "note":"proposed pairwise concordance: 2 of 3 pairs in correct relative order"},
 {"id":"PART-ORD-reversed","type":"ordering","given":["singaw","tubig","yelo"],"correct":["yelo","tubig","singaw"],
  "webCorrect":False,"proposedScoreFraction":0,"status":"PROPOSED-NEEDS-FRED-RULING"},
 {"id":"PART-MATCH-2of3","type":"matching","givenPairs":2,"totalPairs":3,"webCorrect":False,
  "proposedScoreFraction":round(2/3,6),"status":"PROPOSED-NEEDS-FRED-RULING"},
 {"id":"PART-WB-1of2","type":"word-bank","given":["Maynila","Cebu"],"correct":["Maynila","Pilipinas"],
  "webCorrect":False,"proposedScoreFraction":0.5,"status":"PROPOSED-NEEDS-FRED-RULING"},
 {"id":"PART-FILL-similarity","type":"fill-blank","note":"web already binary via similarity>=0.8; no scoreFraction in web",
  "webCorrect":None,"proposedScoreFraction":None,"status":"PROPOSED-NEEDS-FRED-RULING"},
]

vectors = {"schema":"knowly-android-golden-vectors/v1","webCommit":"e12f1dcb55b5db10fb2dc82e4a006f632bce8afe",
 "webAppVersion":"5.3.0","fixedNowMs":NOW,"grading":grading,"similarity":similarity,"srs":srs,
 "gradeFromOutcome":grade_from_outcome,"xpForAnswer":xp_vectors,"xpForReviewGrade":review_xp,
 "levelFromXp":levels,"streak":streak,"seededShuffleAndroidProposed":shuffle,"partialCreditProposed":partial}
open(os.path.join(OUT,"golden-vectors.json"),"w",encoding="utf-8").write(json.dumps(vectors,ensure_ascii=False,indent=2)+"\n")
print({k:(len(v) if isinstance(v,list) else v) for k,v in vectors.items()})
