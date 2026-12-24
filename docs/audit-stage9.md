# שלב 9: עשרת ממצאי Google AI Studio

CI ירוק: 656 בדיקות יחידה (0 כשלים), 63 בדיקות אמולטור (`OK (63 tests)`), lint ו-assemble לשתי האפליקציות.

| # | ממצא | סיווג | טיפול |
|---|---|---|---|
| 1 | `BlockActivity`: Back סוגר את מסך החסימה | באג מאומת (סותר את UI_SPEC_AUDIT) | נוסף `onBackPressedDispatcher.addCallback`, כמו ב-`LockActivity` |
| 2 | `KeeperStore`: נעילת ניסיונות לפי שעון קיר, ללא safe-fail | באג מאומת | הנעילה עוברת ל-`Deadline` (elapsedRealtime + boot id); `checkPin` משתמש ב-`Credential.matches` המשותף (salt/hash ריקים או Base64 פגום = ניסיון כושל). שני הקבצים הטהורים מהליבה מקומפלים ל-Keeper (`sharedCore` ב-`keeper/build.gradle.kts`) ולא מועתקים. נעילה ישנה (שעון קיר) נקראת כ-legacy עם תקרה של 15 דקות |
| 3 | `Policy.clearOwnerRestrictions`: בדיקת קריאה-חוזרת ב-API 23 | סיכון ממשי | ב-API 23 אי אפשר לדעת אם ההגבלה של מנהל אחר; הזריקה באמצע הלולאה הייתה משאירה חסימת הסרה וכד' לא מנוקים. עכשיו `ReleaseGate.clearReadbackFailed` נכשל רק היכן שהמידע ייחוסי (API 24+); על API 23 שער השחרור (`mayGiveUpOwner`) קורא את הסך ומסרב, כמו קודם |
| 4 | `Backups.restore` מסתמך על `RuleStore.readOnly` מעוכב | סיכון ממשי | `RuleRuntime.lockedNow()` (התחייבות פעילה, שבת/חג, לפי השעונים כעת) נבדק ב-restore; התחייבות שרצה מסמנת read-only כבר באתחול `ExtrasStore` |
| 5 | `Updater`: קובץ חלקי, אימות חתימה fail-open, `GET_SIGNATURES`, URL | באג/סיכון מאומת (ארבעה חלקים) | קובץ חלקי נמחק בכשל; חתימה לא ידועה בצד כלשהו = דחייה (`UpdateCheck.sameSigner`, כולל שושלת rotation); `GET_SIGNING_CERTIFICATES` מ-API 28; `isTrustedApkUrl` נעול ל-`https://github.com/hershaleh/Magen/releases/download/` ללא `..`, `?`, `#`, `@` |
| 6 | `scanVideo`: 700 צמתים בשרשור ראשי, ללא recycle, `uptimeMillis` | חלקי | recycle לפני API 33 (אומת חסר) ו-`elapsedRealtime` (שעון שלא עוצר בשינה) תוקנו. הסריקה נשארת על השרשור הראשי: היא חסומה (700 צמתים, עומק 25, אחת ל-600ms), לא נמדדה בעיית ביצועים, והעברה לשרשור אחר היא שינוי ארכיטקטוני שלא נדרש. לא ניתן לאימות כעת: מדידת jank במכשיר אמיתי. פונקציות `walk` אחרות ב-GuardService לא שונו (אותו דפוס, ללא כשל מוכח) |
| 7 | `hasExtra` קודם ל-`d.blocked` | התנהגות מכוונת | זמן נוסף מאושר ע"י שותף (קוד HMAC) מוצע במסך החסימה בכל סיבה חוץ משבת, והמנוע מכבד זאת וגם מעדיף שבת. לא שונתה ההתנהגות; נוספה בדיקה שנועלת את הסדר ואת הוצאת השבת ממסך הבקשה |
| 8 | `trustedNow()` קורא מהאחסון בכל פעם | שיפור קל מאומת | `TrustedNow.pick`: אין קריאת אחסון כשהזמן הנאמן כבר בזיכרון (הוא תמיד חדש יותר מהשמור) |
| 9 | `partnerSecret` ללא הצפנה | סיכון אחר ממה שדווח | הצפנה ב-Keystore לא משנה את מודל האיום: האפליקציה עצמה מציגה את הקוד, ומי שרואה אותו יכול לחשב את קוד האישור בעצמו. התיקון: הקוד מוצג רק מיד אחרי יצירתו (בזיכרון, `pairingCodeVisible`) ולא אחר כך; קוד חדש אפשרי רק כשאין התחייבות. ב-`allowBackup=false` הקובץ נשאר ב-sandbox. לא הוצפן ב-Keystore (מוחלט כלא נדרש להגנה זו; root יכול גם לחלץ מפתח שימושי) |
| 10 | שני workflow ו-`gradle` במקום wrapper | כפילות אמיתית | GitHub מריץ רק `.github/workflows` בשורש; הקובץ `Magen/.github/workflows/build.yml` לא רץ אי פעם ואינו מסונכרן (assembleDebug בלבד): נמחק. הקובץ היחיד משתמש כעת ב-`./gradlew` (אותה גרסה 8.10.2 כמו `gradle-version`) |
