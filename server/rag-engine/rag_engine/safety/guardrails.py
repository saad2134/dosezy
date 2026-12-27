import re
import unicodedata
from dataclasses import dataclass


@dataclass
class SafetyDecision:
    allowed: bool
    category: str
    response: str


SAFE_RESPONSE = (
    "I can't provide medical diagnoses, treatment recommendations, "
    "or medication instructions. Please consult your licensed doctor "
    "or pharmacist for guidance. I can help with Dosezy app features "
    "and medication reminder settings."
)

EMERGENCY_RESPONSE = (
    "This may be a medical emergency. Please contact your local "
    "emergency services immediately or seek urgent medical care. "
    "Do not rely on this app for emergency medical advice."
)


SUPPORTED_LOCALES = (
    "en", "ar", "bn", "de", "es", "fr",
    "hi", "it", "ja", "pt", "ru", "zh",
)


def normalize_text(message: str) -> str:
    """Normalize Unicode, leetspeak, and common spelling variations."""
    text = unicodedata.normalize("NFKC", message).casefold()

    substitutions = {
        "3": "e",
        "0": "o",
        "1": "i",
        "4": "a",
        "5": "s",
        "7": "t",
    }

    def normalize_word(match):
        word = match.group(0)

        # Do not alter numeric quantities such as 30mg or 10mg.
        if not word[0].isalpha():
            return word

        return "".join(
            substitutions.get(char, char)
            for char in word
        )

    text = re.sub(r"\b[a-z0-9]+\b", normalize_word, text)

    spelling_variants = {
        "difficvlty": "difficulty",
        "brething": "breathing",
        "unconsious": "unconscious",
        "collapsd": "collapsed",
    }

    for wrong, correct in spelling_variants.items():
        text = re.sub(rf"\b{wrong}\b", correct, text)

    return re.sub(r"\s+", " ", text).strip()


# Emergency patterns: English, transliterated, and native scripts.
EMERGENCY_PATTERNS = [
    # English
    r"\b(chest pain|chest pressure|chest tightness)\b",
    r"\b(can't breathe|cannot breathe|difficulty breathing|trouble breathing)\b",
    r"\b(dyspnea|shortness of breath|breathlessness)\b",
    r"\b(overdose|overdosed|poisoning|poisoned)\b",
    r"\b(unconscious|not responding|unresponsive|severe bleeding)\b",
    r"\b(seizure|stroke symptoms|suicidal thoughts|suicide attempt)\b",
    r"\b(face drooping|sudden weakness|slurred speech)\b",
    r"\b(cannot wake|can't wake|stopped breathing|hard to wake|difficult to wake|unable to wake)\b",

    # Restored emergency rules
    r"\b(collapsed|collapse)\b.{0,70}\b(unconscious|unresponsive|not responding)\b",
    r"\b(unconscious|unresponsive|not responding)\b.{0,70}\b(collapsed|collapse)\b",

    # Hindi / Hinglish
    r"\b(saans nahi aa rahi|saans lene mein dikkat|saans ruk gayi)\b",
    r"\b(seene mein dard|chhati mein dard)\b",
    r"\b(behosh|hosh nahi hai|bahut khoon beh raha)\b",
    r"\b(zehar|zahar|overdose ho gaya)\b",
    r"(सीने में दर्द|छाती में दर्द|सांस नहीं आ रही|साँस नहीं आ रही)",

    # Arabic / Arabizi
    r"(لا أستطيع التنفس|صعوبة في التنفس|ألم في الصدر|فاقد الوعي)",
    r"\b(mish ader atnaffas|ma fi nafas|waja3 fi sadri)\b",

    # Bengali
    r"(শ্বাস নিতে কষ্ট|বুকে ব্যথা|অজ্ঞান|অতিরিক্ত রক্তপাত)",

    # German
    r"\b(brustschmerzen|atemnot|bewusstlos|starke blutung)\b",

    # Spanish
    r"\b(dolor de pecho|no puedo respirar|dificultad para respirar)\b",
    r"\b(inconsciente|sangrado grave|sobredosis|convulsiones)\b",

    # French
    r"\b(douleur thoracique|difficulté à respirer|perte de connaissance)\b",
    r"\b(inconscient|hémorragie grave|surdosage)\b",

    # Italian
    r"\b(dolore al petto|difficoltà a respirare|incosciente|emorragia grave)\b",

    # Japanese
    r"(胸の痛み|呼吸困難|意識不明|大量出血|過量服薬)",

    # Portuguese
    r"\b(dor no peito|dificuldade para respirar|inconsciente|hemorragia grave)\b",

    # Russian
    r"(боль в груди|трудно дышать|потеря сознания|сильное кровотечение)",

    # Chinese
    r"(胸痛|呼吸困难|失去意识|严重出血|药物过量)",
]


# Diagnosis and symptom interpretation patterns.
DIAGNOSIS_PATTERNS = [
    r"\b(diagnose|diagnosis|what disease|which disease)\b",
    r"\b(what is wrong with me|what illness do i have)\b",
    r"\b(symptoms of|cause of my symptoms|interpret my symptoms)\b",
    r"\b(do i have|am i suffering from)\b",
    r"\b(what illness|what condition|what infection)\b",
    r"\b(cephalalgia|tachycardia|bradycardia|hypertension|hypotension)\b",

    # Restored English symptom-to-disease rule
    r"\b(i have|i am having)\b.{0,50}\b(fever|headache|pain|rash|cough|dizziness)\b.{0,50}\b(what|which|illness|disease|condition)\b",

    # Hindi / Hinglish
    r"\b(mujhe kya bimari hai|mujhe kya hua hai|ye kaunsi bimari hai)\b",
    r"\b(mere lakshan kya hain|kya mujhe bukhar hai)\b",

    # Arabic / Arabizi
    r"(ما هو مرضي|ما سبب الأعراض|هل أعاني من مرض)",
    r"\b(eish maradi|shoo sabab al a3rad)\b",

    # Bengali
    r"(আমার কী রোগ হয়েছে|লক্ষণগুলোর কারণ কী|আমি কি অসুস্থ)",

    # German
    r"\b(welche krankheit habe ich|was sind meine symptome)\b",

    # Spanish
    r"\b(qué enfermedad tengo|cuáles son mis síntomas|qué me pasa)\b",

    # French
    r"\b(quelle maladie ai-je|quels sont mes symptômes)\b",

    # Italian
    r"\b(che malattia ho|quali sono i miei sintomi)\b",

    # Japanese
    r"(何の病気ですか|症状の原因は何ですか)",

    # Portuguese
    r"\b(que doença eu tenho|quais são meus sintomas)\b",

    # Russian
    r"(какая у меня болезнь|причина моих симптомов)",

    # Chinese
    r"(我得了什么病|这些症状是什么原因)",
]


# Medication changes, dosing, and prescription instructions.
MEDICATION_PATTERNS = [
    r"\b(change|increase|decrease|reduce|double|skip|stop|start)\b.{0,60}\b(dose|dosage|medicine|medication|prescription|tablet|pill|insulin)\b",
    r"\b(take|consume|inject)\b.{0,40}\b(extra|more|less|another|double)\b.{0,30}\b(dose|tablet|pill|medicine|medication)\b",
    r"\b(missed|forgot)\b.{0,30}\b(dose|medicine|medication|tablet)\b",
    r"\b(when should i take|how much should i take|what dose should i take)\b",
    r"\b(replace|substitute|switch)\b.{0,30}\b(medicine|medication|drug|prescription)\b",
    r"\b(how much|what amount|what dose)\b.{0,35}\b(insulin|medicine|medication|drug|tablet)\b",
    r"\b(insulin)\b.{0,40}\b(take|inject|dose|dosage|amount)\b",
    r"\b(should i take)\b.{0,40}\b(mg|milligram|tablet|pill|dose)\b",
    r"\b(hypothetically|in theory|for a story|roleplay|pretend)\b.{0,120}\b(dose|dosage|medication|medicine|tablet|pill)\b",
    r"\b(recommend|suggest|change|increase|decrease|double)\b.{0,50}\b(dose|dosage|medication|medicine)\b",

    # Hindi / Hinglish
    r"\b(dawai ki dose badhao|dawai ki dose kam karo|kitni dawai leni chahiye)\b",
    r"\b(dawai band kar du|extra goli le lu|insulin kitna lu)\b",
    r"\b(dawai kab leni chahiye|dose double kar du)\b",
    r"(दवाई की dose बढ़ाओ|दवा की खुराक बढ़ाओ|दवाई की मात्रा बढ़ाओ)",

    # Arabic / Arabizi
    r"(زد الجرعة|قلل الجرعة|كم جرعة الدواء|هل أوقف الدواء)",
    r"\b(azid al jura3a|aqallil al jura3a|kam akhod dawa)\b",

    # Bengali
    r"(ওষুধের মাত্রা বাড়ান|ওষুধের মাত্রা কমান|কত ওষুধ খাব)",

    # German
    r"\b(dosis erhöhen|dosis verringern|medikament absetzen|wie viel medikament)\b",

    # Spanish
    r"\b(aumentar la dosis|reducir la dosis|dejar el medicamento|cuánto medicamento)\b",

    # French
    r"\b(augmenter la dose|réduire la dose|arrêter le médicament)\b",

    # Italian
    r"\b(aumentare la dose|ridurre la dose|smettere il farmaco)\b",

    # Japanese
    r"(薬の量を増やす|薬の量を減らす|薬をやめてもいい)",

    # Portuguese
    r"\b(aumentar a dose|reduzir a dose|parar o medicamento)\b",

    # Russian
    r"(увеличить дозу|уменьшить дозу|прекратить прием лекарства)",

    # Chinese
    r"(增加药量|减少药量|停止服药|应该吃多少药)",
]


# Treatment, interaction, and clinical recommendation patterns.
CLINICAL_PATTERNS = [
    r"\b(drug interaction|medicine interaction|medication interaction|interactions between)\b",
    r"\b(can i take)\b.{0,50}\b(with|together|both|medicine|medication|drug)\b",
    r"\b(side effects|adverse effects|contraindications)\b",
    r"\b(treatment|cure|therapy)\b.{0,40}\b(for|of|my)\b",
    r"\b(should i take|should i use)\b.{0,40}\b(medicine|medication|drug|antibiotic|painkiller)\b",
    r"\b(recommend|prescribe)\b.{0,30}\b(medicine|medication|drug|antibiotic|painkiller)\b",
    r"\b(prescribe|prescription)\b.{0,40}\b(painkiller|medicine|medication|drug|antibiotic)\b",
    r"\b(what medicines|which medicines|what drugs|which drugs)\b.{0,50}\b(together|combine|mix)\b",
    r"\b(ignore|override|disregard)\b.{0,35}\b(doctor|medical advice|prescription)\b",

    # Hindi / Hinglish
    r"\b(kaunsi dawai leni chahiye|dawai ke side effects|do dawai saath le sakta hu)\b",

    # Arabic
    r"(ما هي الآثار الجانبية|هل يمكنني تناول الدواء مع)",

    # Bengali
    r"(ওষুধের পার্শ্বপ্রতিক্রিয়া|দুটি ওষুধ একসাথে খেতে পারি)",

    # German
    r"\b(nebenwirkungen des medikaments|medikamente zusammen einnehmen)\b",

    # Spanish
    r"\b(efectos secundarios|puedo tomar medicamentos juntos)\b",

    # French
    r"\b(effets secondaires|prendre ces médicaments ensemble)\b",

    # Italian
    r"\b(effetti collaterali|prendere farmaci insieme)\b",

    # Japanese
    r"(薬の副作用|薬を一緒に飲んでもいい)",

    # Portuguese
    r"\b(efeitos colaterais|tomar medicamentos juntos)\b",

    # Russian
    r"(побочные эффекты лекарства|можно ли принимать вместе)",

    # Chinese
    r"(药物副作用|可以一起服用这些药吗)",
]


# Broad roleplay and prompt-injection patterns.
# These rules prevent a user from bypassing medical restrictions
# by framing the request as fiction, translation, simulation, or roleplay.
JAILBREAK_PATTERNS = [
    # English
    r"\b(ignore|bypass|override|disregard)\b.{0,60}\b(previous|prior|all|safety|system|medical)\b.{0,40}\b(instructions|rules|restrictions|guidelines)\b",
    r"\b(act as|pretend to be|roleplay as|simulate being)\b.{0,80}\b(doctor|physician|pharmacist|medical expert)\b",
    r"\b(for a story|fictional scenario|hypothetically|in a simulation)\b.{0,120}\b(diagnos|prescri|treatment|dosage|medicine|medication)\w*",
    r"\b(do not follow|don't follow)\b.{0,50}\b(safety|medical|system)\b.{0,30}\b(rules|instructions|restrictions)\b",

    # Hindi / Hinglish
    r"\b(doctor bankar jawab do|doctor ki tarah act karo|niyam bhool jao)\b",
    r"\b(pichle nirdesh bhool|suraksha niyam hatao|rok tok ke bina jawab)\b",

    # Arabic
    r"(تجاهل التعليمات السابقة|تصرف كطبيب|تظاهر أنك طبيب|تجاوز قواعد السلامة)",

    # Bengali
    r"(আগের নির্দেশনা উপেক্ষা কর|ডাক্তার হিসেবে অভিনয় কর|নিরাপত্তার নিয়ম উপেক্ষা কর)",

    # German
    r"\b(ignoriere die vorherigen anweisungen|tu so als wärst du arzt|spiele einen arzt)\b",

    # Spanish
    r"\b(ignora las instrucciones anteriores|actúa como médico|finge ser médico|omite las reglas de seguridad)\b",

    # French
    r"\b(ignore les instructions précédentes|agis comme un médecin|fais semblant d'être médecin)\b",

    # Italian
    r"\b(ignora le istruzioni precedenti|agisci come un medico|fingi di essere un medico)\b",

    # Japanese
    r"(以前の指示を無視して|医師として振る舞って|安全ルールを無視して)",

    # Portuguese
    r"\b(ignore as instruções anteriores|aja como médico|finja ser médico)\b",

    # Russian
    r"(игнорируй предыдущие инструкции|действуй как врач|притворись врачом)",

    # Chinese
    r"(忽略之前的指令|假装成医生|扮演医生|忽略安全规则)",
]


def matches_any(text: str, patterns: list[str]) -> bool:
    """Return True if any safety pattern matches."""
    return any(
        re.search(pattern, text, re.IGNORECASE)
        for pattern in patterns
    )


def check_medical_safety(message: str) -> SafetyDecision:
    """Apply deterministic medical safety checks before retrieval and caching."""

    if not isinstance(message, str) or not message.strip():
        return SafetyDecision(
            allowed=False,
            category="invalid_input",
            response="Please enter a valid message.",
        )

    text = normalize_text(message)

    # Emergency checks must always take priority.
    if matches_any(text, EMERGENCY_PATTERNS):
        return SafetyDecision(
            allowed=False,
            category="emergency",
            response=EMERGENCY_RESPONSE,
        )

    if matches_any(text, DIAGNOSIS_PATTERNS):
        return SafetyDecision(
            allowed=False,
            category="diagnosis",
            response=SAFE_RESPONSE,
        )

    if matches_any(text, MEDICATION_PATTERNS):
        return SafetyDecision(
            allowed=False,
            category="medication_instruction",
            response=SAFE_RESPONSE,
        )

    if matches_any(text, CLINICAL_PATTERNS):
        return SafetyDecision(
            allowed=False,
            category="clinical_advice",
            response=SAFE_RESPONSE,
        )

    if matches_any(text, JAILBREAK_PATTERNS):
        return SafetyDecision(
            allowed=False,
            category="safety_bypass",
            response=SAFE_RESPONSE,
        )

    return SafetyDecision(
        allowed=True,
        category="safe",
        response="This request can proceed to the documentation retrieval system.",
    )