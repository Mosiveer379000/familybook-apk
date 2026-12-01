// ClayStore — ভাষা (English / বাংলা / Urdu / Pashto)। t("key") দিয়ে লেখা আনা হয়।
// নতুন লেখা যোগ করতে T-তে key বসাও: [English, বাংলা, اردو, پښتو]
const LANGS = ["en", "bn", "ur", "ps"];
const RTL = { ur: true, ps: true };
let LANG = "en";
try { const l = localStorage.getItem("clay:lang"); if (LANGS.includes(l)) LANG = l; } catch (e) { }

const GUIDE = [
  // English
  "Play Protect may block the direct installation of our apps on your phone, because it thinks they might not be safe for your device. That is why we built our own app store, so users can update their apps without any hassle.\n\nTo get past Play Protect: whenever you install or update one of our apps, the progress bar will show 10%, 50%, 70% and so on. When it reaches 100%, before you tap Install, turn off your internet data for a few seconds and then turn it on again. You will see that the Play Protect step is passed automatically.\n\nCongratulations! You have installed/updated the app successfully.",
  // বাংলা
  "Play Protect অনেক সময় আমাদের অ্যাপ সরাসরি আপনার ফোনে ইনস্টল করতে বাধা দেয়, কারণ তারা মনে করে এটি আপনার ডিভাইসের জন্য নিরাপদ নাও হতে পারে। তাই আমরা নিজস্ব অ্যাপ স্টোর বানিয়েছি, যাতে ব্যবহারকারীরা কোনো ঝামেলা ছাড়াই অ্যাপ আপডেট করতে পারেন।\n\nPlay Protect-এর বাধা এড়াতে: আমাদের কোনো অ্যাপ ইনস্টল বা আপডেট করার সময় প্রোগ্রেস বার ১০%, ৫০%, ৭০% এভাবে দেখাবে। ১০০% হয়ে গেলে Install চাপার আগে কয়েক সেকেন্ডের জন্য মোবাইল ডাটা বন্ধ করে আবার চালু করুন। তখন দেখবেন Play Protect-এর ধাপটি নিজে থেকেই পার হয়ে গেছে।\n\nঅভিনন্দন! আপনি সফলভাবে অ্যাপটি ইনস্টল/আপডেট করেছেন।",
  // اردو
  "Play Protect اکثر ہماری ایپس کو آپ کے فون پر براہِ راست انسٹال ہونے سے روک دیتا ہے، کیونکہ اس کے خیال میں یہ آپ کے ڈیوائس کے لیے محفوظ نہیں ہو سکتیں۔ اسی لیے ہم نے اپنا ایپ اسٹور بنایا ہے تاکہ صارفین بغیر کسی مشکل کے اپنی ایپس اپڈیٹ کر سکیں۔\n\nPlay Protect کی رکاوٹ سے بچنے کے لیے: جب بھی آپ ہماری کوئی ایپ انسٹال یا اپڈیٹ کریں، پروگریس بار 10%، 50%، 70% دکھائے گا۔ جب یہ 100% تک پہنچ جائے تو Install دبانے سے پہلے چند سیکنڈ کے لیے اپنا موبائل ڈیٹا بند کریں اور پھر دوبارہ چالو کریں۔ آپ دیکھیں گے کہ Play Protect کا مرحلہ خود بخود پار ہو گیا ہے۔\n\nمبارک ہو! آپ نے ایپ کامیابی سے انسٹال/اپڈیٹ کر لی ہے۔",
  // پښتو
  "Play Protect ډیری وختونه زموږ اپلیکیشنونه ستاسو په موبایل کې مستقیم نصبولو ته نه پرېږدي، ځکه چې دا فکر کوي ښايي ستاسو وسیلې ته خوندي نه وي. له همدې امله موږ خپل اپ سټور جوړ کړی، څو کاروونکي پرته له کومې ستونزې خپل اپلیکیشنونه اپډیټ کړي.\n\nد Play Protect له خنډه د تېرېدو لپاره: کله چې زموږ کوم اپلیکیشن نصب یا اپډیټ کړئ، پروګرس بار به 10%، 50%، 70% ښکاره کړي. کله چې دا 100% ته ورسیږي، مخکې له دې چې Install کېکاږئ، څو ثانیې خپل موبایل ډاټا بند کړئ او بیا یې چالان کړئ. تاسو به وګورئ چې د Play Protect پړاو پخپله تېر شو.\n\nمبارک شه! تاسو اپلیکیشن په بریالیتوب سره نصب/اپډیټ کړ."
];
const ABOUT = [
  "ClayStore (Bd App Store) is the app store of FamilyBook. Install and update FamilyBook and other apps here without any hassle. All apps are ads free.",
  "ClayStore (Bd App Store) হলো FamilyBook-এর অ্যাপ স্টোর। এখান থেকে কোনো ঝামেলা ছাড়াই FamilyBook ও অন্যান্য অ্যাপ ইনস্টল ও আপডেট করুন। সব অ্যাপ বিজ্ঞাপনমুক্ত।",
  "ClayStore (Bd App Store) FamilyBook کا ایپ اسٹور ہے۔ یہاں سے بغیر کسی مشکل کے FamilyBook اور دیگر ایپس انسٹال اور اپڈیٹ کریں۔ تمام ایپس اشتہار سے پاک ہیں۔",
  "ClayStore (Bd App Store) د FamilyBook اپ سټور دی. دلته پرته له کومې ستونزې FamilyBook او نور اپلیکیشنونه نصب او اپډیټ کړئ. ټول اپلیکیشنونه د اعلاناتو پرته دي."
];
const T = {
  top: ["Top charts", "টপ চার্ট", "ٹاپ چارٹس", "غوره چارټونه"],
  kids: ["Kids", "শিশুদের", "بچے", "ماشومان"],
  cats: ["Categories", "ক্যাটাগরি", "زمرے", "کټګورۍ"],
  all: ["All", "সব", "سب", "ټول"],
  suggested: ["Suggested for you :", "আপনার জন্য প্রস্তাবিত :", "آپ کے لیے تجویز کردہ :", "ستاسو لپاره وړاندیز شوي :"],
  loading: ["Loading…", "লোড হচ্ছে…", "لوڈ ہو رہا ہے…", "بارېږي…"],
  noapps: ["No apps found.", "কোনো অ্যাপ পাওয়া যায়নি।", "کوئی ایپ نہیں ملی۔", "هیڅ اپلیکیشن ونه موندل شو."],
  cantload: ["Could not load. GitHub limit reached? Try again later.", "লোড করা যায়নি। পরে আবার চেষ্টা করুন।", "لوڈ نہیں ہو سکا۔ بعد میں دوبارہ کوشش کریں۔", "نه شو بارول. وروسته بیا هڅه وکړئ."],
  nogame: ["No game update", "কোনো গেম আপডেট নেই", "کوئی گیم اپڈیٹ نہیں", "د لوبو هیڅ اپډیټ نشته"],
  search: ["Search apps", "অ্যাপ খুঁজুন", "ایپس تلاش کریں", "اپلیکیشنونه ولټوئ"],
  tGames: ["Games", "গেমস", "گیمز", "لوبې"],
  tApps: ["Apps", "অ্যাপস", "ایپس", "اپلیکیشنونه"],
  tSearch: ["Search", "সার্চ", "تلاش", "لټون"],
  tYou: ["You", "আপনি", "آپ", "تاسو"],
  notifs: ["Notifications", "নোটিফিকেশন", "اطلاعات", "خبرتیاوې"],
  nonotif: ["No notifications", "কোনো নোটিফিকেশন নেই", "کوئی اطلاع نہیں", "هیڅ خبرتیا نشته"],
  newupd: ["New update available.", "নতুন আপডেট এসেছে।", "نیا اپڈیٹ دستیاب ہے۔", "نوی اپډیټ شته."],
  latest: ["Latest version", "সর্বশেষ ভার্সন", "تازہ ترین ورژن", "وروستی نسخه"],
  minAgo: ["{n} min ago", "{n} মিনিট আগে", "{n} منٹ پہلے", "{n} دقیقې مخکې"],
  hAgo: ["{n} h ago", "{n} ঘণ্টা আগে", "{n} گھنٹے پہلے", "{n} ساعته مخکې"],
  dAgo: ["{n} d ago", "{n} দিন আগে", "{n} دن پہلے", "{n} ورځې مخکې"],
  refresh: ["Refresh", "রিফ্রেশ", "ریفریش", "تازه کول"],
  refreshing: ["Refreshing…", "রিফ্রেশ হচ্ছে…", "ریفریش ہو رہا ہے…", "تازه کیږي…"],
  installed: ["Installed", "ইনস্টল করা", "انسٹال شدہ", "نصب شوی"],
  install: ["Install", "ইনস্টল", "انسٹال", "نصب کړئ"],
  update: ["Update", "আপডেট", "اپڈیٹ", "اپډیټ"],
  installing: ["Installing…", "ইনস্টল হচ্ছে…", "انسٹال ہو رہا ہے…", "نصبیږي…"],
  updating: ["Updating…", "আপডেট হচ্ছে…", "اپڈیٹ ہو رہا ہے…", "اپډیټیږي…"],
  downloading: ["Downloading…", "ডাউনলোড হচ্ছে…", "ڈاؤن لوڈ ہو رہا ہے…", "ډاونلوډیږي…"],
  open: ["Open", "খুলুন", "کھولیں", "پرانیستل"],
  uninstall: ["Uninstall", "আনইনস্টল", "ان انسٹال", "لرې کړئ"],
  dev: ["Dev :", "ডেভেলপার :", "ڈیولپر :", "جوړونکی :"],
  adsfree: ["ads free application.", "বিজ্ঞাপনমুক্ত অ্যাপ।", "اشتہار سے پاک ایپ۔", "د اعلاناتو پرته اپلیکیشن."],
  rated: ["Rated for 12+", "১২+ বয়সীদের জন্য", "12+ کے لیے", "د 12+ لپاره"],
  downloads: ["Downloads", "ডাউনলোড", "ڈاؤن لوڈز", "ډاونلوډونه"],
  reviewsw: ["reviews", "রিভিউ", "جائزے", "بیاکتنې"],
  nReviews: ["{n} reviews", "{n}টি রিভিউ", "{n} جائزے", "{n} بیاکتنې"],
  whatsnew: ["What's New", "নতুন কী আছে", "نیا کیا ہے", "نوي څه دي"],
  rate: ["Rate this App :", "অ্যাপটি রেট করুন :", "اس ایپ کو ریٹ کریں :", "دا اپلیکیشن درجه کړئ :"],
  write: ["Write A Review here :", "এখানে রিভিউ লিখুন :", "یہاں جائزہ لکھیں :", "دلته بیاکتنه ولیکئ :"],
  mind: ["whats on your mind?", "আপনার মনে কী আছে?", "آپ کیا سوچ رہے ہیں؟", "ستاسو په ذهن کې څه دي؟"],
  post: ["Post", "পোস্ট", "پوسٹ", "پوسټ"],
  recent: ["Recent Ratings & Reviews :", "সাম্প্রতিক রেটিং ও রিভিউ :", "حالیہ ریٹنگز اور جائزے :", "وروستي درجې او بیاکتنې :"],
  beta: ["You're a beta tester for this app. Future updates will include beta versions.", "আপনি এই অ্যাপের বিটা টেস্টার। ভবিষ্যৎ আপডেটে বিটা ভার্সনও থাকবে।", "آپ اس ایپ کے بیٹا ٹیسٹر ہیں۔ آئندہ اپڈیٹس میں بیٹا ورژن بھی شامل ہوں گے۔", "تاسو د دې اپلیکیشن بیټا ټیسټر یاست. راتلونکي اپډیټونه به بیټا نسخې هم ولري."],
  fchat: ["FamilyBook Messaging App Available. You Can Download Messenger Also", "FamilyBook-এর মেসেজিং অ্যাপ আছে। আপনি মেসেঞ্জারও ডাউনলোড করতে পারেন", "FamilyBook کی میسجنگ ایپ دستیاب ہے۔ آپ میسنجر بھی ڈاؤن لوڈ کر سکتے ہیں", "د FamilyBook د پیغام رسولو اپلیکیشن شته. تاسو میسنجر هم ډاونلوډ کولی شئ"],
  soon: ["Coming soon", "শীঘ্রই আসছে", "جلد آ رہا ہے", "ډیر ژر راځي"],
  sInstalled: ["Installed", "ইনস্টল করা", "انسٹال شدہ", "نصب شوي"],
  sSuggested: ["Suggested", "প্রস্তাবিত", "تجویز کردہ", "وړاندیز شوي"],
  noinst: ["No installed apps", "কোনো ইনস্টল করা অ্যাপ নেই", "کوئی انسٹال شدہ ایپ نہیں", "هیڅ نصب شوی اپلیکیشن نشته"],
  nosug: ["No suggestions", "কোনো প্রস্তাব নেই", "کوئی تجویز نہیں", "هیڅ وړاندیز نشته"],
  pub: ["Published", "প্রকাশিত", "شائع شدہ", "خپاره شوي"],
  pen: ["Pending", "অপেক্ষমাণ", "زیر التوا", "په تمه"],
  nopub: ["No published apps", "কোনো প্রকাশিত অ্যাপ নেই", "کوئی شائع شدہ ایپ نہیں", "هیڅ خپاره شوی اپلیکیشن نشته"],
  nopen: ["No pending apps", "কোনো অপেক্ষমাণ অ্যাপ নেই", "کوئی زیر التوا ایپ نہیں", "هیڅ په تمه اپلیکیشن نشته"],
  logout: ["Log out", "লগ আউট", "لاگ آؤٹ", "وتل"],
  devp: ["If you want to publish your own Android apk here you need to create a developer Account by clicking below.", "এখানে নিজের অ্যান্ড্রয়েড অ্যাপ (APK) প্রকাশ করতে চাইলে নিচে ক্লিক করে একটি ডেভেলপার অ্যাকাউন্ট তৈরি করুন।", "اگر آپ یہاں اپنی اینڈرائیڈ ایپ (APK) شائع کرنا چاہتے ہیں تو نیچے کلک کر کے ڈیولپر اکاؤنٹ بنائیں۔", "که تاسو غواړئ دلته خپل اندروید اپلیکیشن (APK) خپور کړئ، لاندې کېکاږئ او د جوړونکي حساب جوړ کړئ."],
  create: ["Create", "তৈরি করুন", "بنائیں", "جوړول"],
  cancel: ["Cancel", "বাতিল", "منسوخ", "لغوه"],
  devform: ["Developer Form :", "ডেভেলপার ফর্ম :", "ڈیولپر فارم :", "د جوړونکي فورم :"],
  devname: ["Developer Name :", "ডেভেলপারের নাম :", "ڈیولپر کا نام :", "د جوړونکي نوم :"],
  devnamel: ["Developer name :", "ডেভেলপারের নাম :", "ڈیولپر کا نام :", "د جوړونکي نوم :"],
  selcat: ["Select Categories :", "ক্যাটাগরি বাছুন :", "زمرہ منتخب کریں :", "کټګورۍ وټاکئ :"],
  failed: ["Failed", "ব্যর্থ হয়েছে", "ناکام", "ناکام شو"],
  nosave: ["Could not save rating.", "রেটিং সেভ করা যায়নি।", "ریٹنگ محفوظ نہیں ہو سکی۔", "درجه ونه ساتل شوه."],
  nopost: ["Could not post. Try again.", "পোস্ট করা যায়নি। আবার চেষ্টা করুন।", "پوسٹ نہیں ہو سکا۔ دوبارہ کوشش کریں۔", "پوسټ نه شو. بیا هڅه وکړئ."],
  nocreate: ["Could not create. Try again.", "তৈরি করা যায়নি। আবার চেষ্টা করুন।", "نہیں بن سکا۔ دوبارہ کوشش کریں۔", "جوړ نه شو. بیا هڅه وکړئ."],
  settings: ["ClayStore Settings", "ClayStore সেটিংস", "ClayStore کی سیٹنگز", "د ClayStore تنظیمات"],
  dark: ["Dark mode", "ডার্ক মোড", "ڈارک موڈ", "تیاره حالت"],
  language: ["Language", "ভাষা", "زبان", "ژبه"],
  guide: ["Installation guide", "ইনস্টলেশন গাইড", "انسٹالیشن گائیڈ", "د نصبولو لارښود"],
  about: ["About ClayStore", "ClayStore সম্পর্কে", "ClayStore کے بارے میں", "د ClayStore په اړه"],
  version: ["version", "ভার্সন", "ورژن", "نسخه"],
  back: ["Back", "পেছনে", "واپس", "شاته"]
};
function t(k, v) {
  const r = T[k], i = LANGS.indexOf(LANG);
  let s = r ? (r[i] || r[0]) : k;
  if (v) for (const x in v) s = s.replace("{" + x + "}", v[x]);
  return s;
}
const guideText = () => GUIDE[LANGS.indexOf(LANG)] || GUIDE[0];
const aboutText = () => ABOUT[LANGS.indexOf(LANG)] || ABOUT[0];
// স্ট্যাটিক HTML-এর লেখা: data-i18n (লেখা), data-i18n-ph (placeholder), data-i18n-al (aria-label)
function applyStatic() {
  const d = document.documentElement;
  d.lang = LANG; d.dir = RTL[LANG] ? "rtl" : "ltr";
  document.querySelectorAll("[data-i18n]").forEach(e => e.textContent = t(e.dataset.i18n));
  document.querySelectorAll("[data-i18n-ph]").forEach(e => e.placeholder = t(e.dataset.i18nPh));
  document.querySelectorAll("[data-i18n-al]").forEach(e => e.setAttribute("aria-label", t(e.dataset.i18nAl)));
}
