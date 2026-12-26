# חתימת גרסאות (Release)

## עקרונות
- `Magen/magen-debug.keystore` הוא מפתח **ציבורי** (סיסמה `android`, נמצא ב-Git). הוא משמש רק לבניות debug (בדיקות, פיתוח) ואסור להפיץ APK החתום בו.
- גרסת release חתומה רק במפתח פרטי שמגיע מהסביבה: משתני סביבה או `~/.gradle/gradle.properties`. אין קובץ מפתח, סיסמה או alias במאגר.
- בלי נתוני חתימה, `assembleRelease` נכשל עם הודעה ברורה (`Release signing is not configured`). אין נפילה שקטה למפתח ה-debug.
- ה-workflow בודק שה-APK אינו debuggable ושאינו חתום במפתח ה-debug הציבורי.

## פעולה חד־פעמית שלך (יצירת המפתח)
המפתח נוצר אצלך, לא ב-CI ולא על ידי Claude, כדי שהחלק הפרטי לא יעבור בשום לוג.

1. במחשב שלך (נדרש Java):
   ```
   keytool -genkeypair -v -keystore magen-release.jks -alias magen -keyalg RSA -keysize 4096 -validity 10000
   ```
   בחר סיסמה חזקה (אפשר אותה סיסמה למפתח ולקובץ). שמור את `magen-release.jks` ואת הסיסמה במקום מגובה ופרטי (מנהל סיסמאות). **אל תשים אותם ב-Git.** אובדן המפתח = אי אפשר לעדכן את ההתקנות.
2. הפוך ל-base64 (שורה אחת):
   - Linux: `base64 -w0 magen-release.jks`
   - macOS: `base64 -i magen-release.jks | tr -d '\n'`
3. ב-GitHub: **Settings → Secrets and variables → Actions → New repository secret**, וצור ארבעה:
   - `MAGEN_KEYSTORE_BASE64` — פלט ה-base64
   - `MAGEN_KEYSTORE_PASSWORD` — סיסמת הקובץ
   - `MAGEN_KEY_ALIAS` — `magen`
   - `MAGEN_KEY_PASSWORD` — סיסמת המפתח
4. ב-**Settings → Actions → General → Fork pull request workflows**: השאר "Require approval" ואל תסמן "Send secrets to workflows from pull requests".
5. מחק את עותק ה-base64 מהקליפבורד והמסוף. הפעל מחדש את ה-workflow.

## בנייה מקומית של release
בקובץ `~/.gradle/gradle.properties` (לא בפרויקט):
```
MAGEN_KEYSTORE_FILE=/path/to/magen-release.jks
MAGEN_KEYSTORE_PASSWORD=...
MAGEN_KEY_ALIAS=magen
MAGEN_KEY_PASSWORD=...
```
ואז `./gradlew :app:assembleRelease`. בלי ההגדרות הבנייה נכשלת בכוונה.

## ה-workflow
- `release-selftest`: בונה release עם מפתח זמני שנוצר על ה-runner ונזרק. מוכיח שהצנרת עובדת, שה-APK אינו debuggable ואינו חתום במפתח הציבורי, ושבנייה בלי נתוני חתימה נכשלת. אינו משתמש ב-Secrets.
- `release-build`: חותם במפתח הפרטי מה-Secrets. אם חסר Secret — נכשל עם `Release signing secrets are missing` ולא בונה כלום. הקובץ נכתב ל-`$RUNNER_TEMP` בלבד, הסיסמאות ממוסכות, ורק ה-APK החתום מועלה כ-artifact.
- ה-workflow מופעל רק ב-`push` וב-`workflow_dispatch` (אין `pull_request` ואין `pull_request_target`), ולכן PR ממאגר חיצוני לא מריץ אותו ואינו מגיע ל-Secrets. בדיקה אוטומטית (`Stage93Test`) שומרת על זה.
- `release` (פרסום, רק ב-main) מחכה ל-`release-build`.

## השלכה על התקנות קיימות
APK החתום במפתח חדש **לא מתעדכן מעל** התקנה החתומה במפתח ה-debug הישן (Android דוחה חתימה שונה, וגם `Updater` של Magen דוחה אותו). בשלב הפיתוח הנוכחי: מסירים את Magen מהמכשיר ומתקינים מחדש. מה שנאבד בהסרה: הגדרות ונתונים של Magen. Device Owner שהוגדר על Magen נדרש להגדרה מחדש, ולכן מכשיר ש-Magen הוא Device Owner בו דורש שחרור מסודר (שער השחרור הבטוח) לפני החלפה. אל תעשה זאת על מכשיר אמיתי בלי תכנון. ב-Keeper, ה"נעיצה" של Magen נקשרת לתעודת החתימה, ולכן יש לבצע העברת בעלות מחדש אחרי ההחלפה.
- ה-Keeper נחתם עדיין במפתח ה-debug (לא מופץ).
