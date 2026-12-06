package com.familybook.app;

import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NID / জন্ম নিবন্ধনের OCR লেখা থেকে ফর্ম পূরণের তথ্য বের করে (শুধু ইংরেজি লাইন পড়া হয়)।
 *  - বাংলাদেশি: "Government of the People's Republic of Bangladesh" লেখা পাওয়া গেলে
 *  - নাম: "Name" লেবেলের পরের ইংরেজি লাইন (NID-তে বড় হাতের, জন্ম নিবন্ধনে Title Case — দুটোই চলে)
 *  - জেন্ডার: "Sex : Male/Female" লেখা থাকলে সেটা (জন্ম নিবন্ধন); নাহলে নামের শুরুতে Mohammad/Md/Mohd
 *    (বা বাংলা মোহাম্মদ/মোঃ) থাকলে Male, নাহলে খালি
 *  - নম্বর: ১৭ ডিজিটের হলে প্রথম ৪ ডিজিট = জন্মসাল — না মিললে ভেরিফাই হয় না (OCR ভুল ধরার জন্য)
 *  - জন্মতারিখ ও নম্বর (10/13/17 ডিজিট): NidTextParser দিয়ে
 */
final class NidAutoFill {
    private NidAutoFill() { }

    // ------------------------------------------------------------------ দেশ-প্রোফাইল
    /**
     * প্রতিটি দেশের কার্ড চেনার নিয়ম এক জায়গায়। নতুন দেশ যোগ করতে শুধু একটি Country বানিয়ে COUNTRIES-এ বসাও:
     *  - nationality : ফর্মের Nationality ঘরে যা বসবে (যেমন "Bangladesh")
     *  - enHeader    : কার্ডের ইংরেজি সরকারি শিরোনাম (ফাজি মিল; ML Kit শুধু ইংরেজি পড়ে)
     *  - nativeMarks : কার্ডের নিজ ভাষার শিরোনাম/শব্দ (OCR যদি পড়তে পারে, বাড়তি প্রমাণ হিসেবে)
     *  - idLengths   : এই দেশের কার্ড-নম্বরের বৈধ ডিজিট সংখ্যা
     */
    static final class Country {
        final String code, nationality, demonym, enHeader;
        final String[] nativeMarks;
        final int[] idLengths;
        Country(String code, String nationality, String demonym, String enHeader, String[] nativeMarks, int[] idLengths) {
            this.code = code; this.nationality = nationality; this.demonym = demonym;
            this.enHeader = enHeader; this.nativeMarks = nativeMarks; this.idLengths = idLengths;
        }
        boolean validLength(int n) {
            for (int l : idLengths) if (l == n) return true;
            return false;
        }
    }

    /** বাংলাদেশ: "গণপ্রজাতন্ত্রী বাংলাদেশ সরকার" / "Government of the People's Republic of Bangladesh" */
    static final Country BANGLADESH = new Country("BD", "Bangladesh", "Bangladeshi",
            "PEOPLES REPUBLIC BANGLADESH",
            new String[]{"\u0997\u09A3\u09AA\u09CD\u09B0\u099C\u09BE\u09A4\u09A8\u09CD\u09A4\u09CD\u09B0\u09C0",     // গণপ্রজাতন্ত্রী
                    "\u09AC\u09BE\u0982\u09B2\u09BE\u09A6\u09C7\u09B6 \u09B8\u09B0\u0995\u09BE\u09B0",                 // বাংলাদেশ সরকার
                    "\u099C\u09BE\u09A4\u09C0\u09AF\u09BC \u09AA\u09B0\u09BF\u099A\u09AF\u09BC \u09AA\u09A4\u09CD\u09B0",         // জাতীয় পরিচয় পত্র
                    "\u099C\u09A8\u09CD\u09AE \u09A8\u09BF\u09AC\u09A8\u09CD\u09A7\u09A8"},                              // জন্ম নিবন্ধন
            new int[]{10, 13, 16, 17});   // 16: স্যাম্পল জন্ম নিবন্ধনের নম্বর ১৬ ডিজিটের (আসল সনদ ১৭)

    /** পরে অন্য দেশ এখানে যোগ হবে (যেমন INDIA, PAKISTAN ...) */
    private static final Country[] COUNTRIES = {BANGLADESH};

    static final class Result {
        Country country;        // কার্ড যে দেশের মনে হলো; না পেলে null
        String nationality;     // country.nationality (ফর্মের Nationality ঘর)
        String docType;         // "NID" (জাতীয় পরিচয়পত্র) / "BRC" (জন্ম নিবন্ধন) / null
        boolean bangladeshi;
        String name;      // Title Case, যেমন "Mohammad Masud Alam"; না পেলে null
        String dob;       // dd/MM/yyyy; না পেলে null
        String nid;       // শুধু ডিজিট; না পেলে null
        boolean male;     // Male পাওয়া গেলে true
        String gender;    // "Male" / "Female" / null (পাওয়া না গেলে হাতে বাছতে হবে)
        boolean yearOk = true;   // ১৭ ডিজিট নম্বরের প্রথম ৪ ডিজিট = জন্মসাল কি না
        boolean nidLenOk = true;   // নম্বরের ডিজিট সংখ্যা দেশের নিয়মে বৈধ কি না
        boolean dobOk = true;      // জন্মতারিখ বাস্তবসম্মত (১৯০০ – আজ) কি না
        /** চারটি তথ্যই (দেশ, নাম, জন্মতারিখ, নম্বর) পাওয়া ও পরস্পর মিললে তবেই true — একটিও ভুল হলে ভেরিফাই হয় না */
        boolean verified() {
            return country != null && name != null && dob != null && nid != null
                    && yearOk && nidLenOk && dobOk && name.replace(" ", "").length() >= 4;
        }
    }

    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "GOVERNMENT", "PEOPLE", "PEOPLES", "REPUBLIC", "BANGLADESH", "NATIONAL", "CARD", "DATE",
            "BIRTH", "NAME", "FATHER", "MOTHER", "NID", "NO", "REGISTRATION", "CERTIFICATE", "OF", "THE",
            "NATIONALITY", "BANGLADESHI", "SEX", "FEMALE", "MALE", "PLACE", "ADDRESS", "PERMANENT", "WORD",
            "ISSUANCE", "OFFICE", "REGISTRAR", "DEATH", "UNION", "PARISHAD", "RULE"));

    private static final Pattern NAME_INLINE = Pattern.compile("^[^A-Za-z]{0,12}name\\b[:\\s]*(.*)$", Pattern.CASE_INSENSITIVE);   // শুরুতে বাংলা/চিহ্নের ময়লা থাকলেও চলে

    static Result parse(String text) {
        Result r = new Result();
        if (text == null) return r;
        text = normalize(text);
        r.country = detectCountry(text);
        r.bangladeshi = r.country == BANGLADESH;
        r.nationality = r.country == null ? null : r.country.nationality;
        r.dob = NidTextParser.extractDob(text);
        r.nid = NidTextParser.extractNidNumber(text);
        r.name = extractName(text);
        r.gender = extractGender(text, r.name);
        r.male = "Male".equals(r.gender);
        r.docType = docType(text, r.nid);
        if (r.dob != null) {
            int y = Integer.parseInt(r.dob.substring(6));
            r.dobOk = y >= 1900 && y <= Calendar.getInstance().get(Calendar.YEAR);
        }
        if (r.nid != null && r.country != null) r.nidLenOk = r.country.validLength(r.nid.length());
        if (r.nid != null && (r.nid.length() == 17 || r.nid.length() == 16) && r.dob != null) {
            r.yearOk = r.nid.startsWith(r.dob.substring(6));
        }
        return r;
    }

    /** বাংলা অঙ্ক (০-৯) → 0-9; অদৃশ্য ZWJ/ZWNJ বাদ — যাতে নম্বর/তারিখ/বাংলা শিরোনাম ঠিকঠাক মেলে */
    static String normalize(String t) {
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= '\u09E6' && c <= '\u09EF') sb.append((char) ('0' + (c - '\u09E6')));
            else if (c == '\u200C' || c == '\u200D') continue;
            else if (c == '\u09DF') sb.append("\u09AF\u09BC");        // য় (একক অক্ষর) → য + নুক্তা
            else if (c == '\u09DC') sb.append("\u09A1\u09BC");        // ড়
            else if (c == '\u09DD') sb.append("\u09A2\u09BC");        // ঢ়
            else sb.append(c);
        }
        return sb.toString();
    }

    /** সবচেয়ে ভালো মিলের দেশ (ইংরেজি শিরোনাম ≥ ০.৬৭ বা নিজ ভাষার শিরোনাম পেলে); কিছুই না মিললে null */
    static Country detectCountry(String text) {
        Country best = null;
        float bestScore = 0f;
        for (Country c : COUNTRIES) {
            float sc = NidTextParser.nameScore(text, c.enHeader);
            for (String m : c.nativeMarks) {
                if (text.contains(m)) { sc = Math.max(sc, 1f); break; }
            }
            if (sc >= 0.67f && sc > bestScore) { best = c; bestScore = sc; }
        }
        return best;
    }

    private static String docType(String text, String nid) {
        String low = text.toLowerCase(Locale.ROOT);
        boolean birth = low.contains("birth registration") || low.contains("birth certificate")
                || text.contains("\u099C\u09A8\u09CD\u09AE \u09A8\u09BF\u09AC\u09A8\u09CD\u09A7\u09A8");
        if (nid != null && (nid.length() == 17 || nid.length() == 16) && birth) return "BRC";
        if (birth) return "BRC";
        return nid == null ? null : "NID";
    }

    // ---------------------------------------------------------------- নাম
    private static String extractName(String text) {
        String[] lines = text.split("\\r?\\n");
        // ১) "Name" লেবেলের পরের লাইন
        for (int i = 0; i < lines.length; i++) {
            Matcher m = NAME_INLINE.matcher(lines[i]);
            boolean label = m.matches() && lines[i].trim().length() <= 60;
            String letters = lines[i].toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
            boolean bareLabel = letters.length() <= 5 && NidTextParser.editDistance(letters, "NAME") <= 1;
            if (label) {
                String c = candidate(m.group(1), true);
                if (c != null) return c;
            }
            if (label || bareLabel) {
                for (int j = i + 1; j <= i + 8 && j < lines.length; j++) {   // কলাম-ভিত্তিক OCR-এ Name-এর পর Mother/Nationality/Father লেবেল পেরিয়ে মান আসে
                    String c = candidate(lines[j], true);
                    if (c != null) return c;
                }
            }
        }
        // ২) না পেলে: কমপক্ষে ২ শব্দের প্রথম বড় হাতের লাইন
        for (String l : lines) {
            String c = candidate(l, false);
            if (c != null && c.contains(" ")) return c;
        }
        return null;
    }

    /** লাইনটি ইংরেজি বড় হাতের নাম হলে Title Case-এ ফেরত, নাহলে null */
    private static String candidate(String line, boolean anyCase) {
        if (line == null) return null;
        String l = line.trim();
        if (l.length() < 5) return null;
        int letters = 0, upper = 0, nonSpace = 0;
        for (int i = 0; i < l.length(); i++) {
            char c = l.charAt(i);
            if (c == ' ') continue;
            nonSpace++;
            if (c >= 'A' && c <= 'Z') { letters++; upper++; }
            else if (c >= 'a' && c <= 'z') letters++;
            else if (c == '.') { /* Md. */ }
        }
        if (nonSpace == 0 || letters < 0.85f * nonSpace) return null;      // বাংলা/সংখ্যা মেশানো লাইন বাদ
        if (!anyCase && upper < 0.9f * letters) return null;               // লেবেল ছাড়া খুঁজলে শুধু বড় হাতের লাইন
        String clean = l.replaceAll("[^A-Za-z. ]", " ").replaceAll("\\s+", " ").trim();
        StringBuilder sb = new StringBuilder();
        for (String w : clean.split(" ")) {
            String key = w.replace(".", "").toUpperCase(Locale.ROOT);
            if (key.isEmpty()) continue;
            if (STOP.contains(key)) return null;
            if (sb.length() > 0) sb.append(' ');
            sb.append(key.charAt(0)).append(key.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.length() >= 4 ? sb.toString() : null;
    }

    // ------------------------------------------------------------- জেন্ডার
    private static final Pattern SEX = Pattern.compile("\\bsex\\b[^A-Za-z]{0,6}([A-Za-z]{3,7})", Pattern.CASE_INSENSITIVE);

    private static String extractGender(String text, String name) {
        if (text != null) {
            Matcher m = SEX.matcher(text);
            while (m.find()) {
                String w = m.group(1).toUpperCase(Locale.ROOT);
                if (NidTextParser.editDistance(w, "FEMALE") <= 1) return "Female";
                if (NidTextParser.editDistance(w, "MALE") <= 1) return "Male";
            }
        }
        return isMale(name, text) ? "Male" : null;
    }

    private static boolean isMale(String name, String fullText) {
        if (fullText != null && (fullText.contains("\u09AE\u09CB\u09B9\u09BE\u09AE\u09CD\u09AE\u09A6")      // মোহাম্মদ
                || fullText.contains("\u09AE\u09CB\u0983"))) return true;                                    // মোঃ
        if (name == null) return false;
        String first = name.split(" ")[0].toUpperCase(Locale.ROOT);
        if (first.equals("MD") || first.equals("MOHD")) return true;
        return first.length() >= 6 && NidTextParser.editDistance(first, "MOHAMMAD") <= 1
                || first.equals("MUHAMMAD") || first.equals("MOHAMMED") || first.equals("MOHAMAD");
    }
}
