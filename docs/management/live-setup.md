# הקמת מערכת הניהול החיה והפרטית — צעדים להרצה על ידך

מצב נוכחי: **הקוד כתוב ונבדק מול סימולציות (GitHub ו-Cloudflare Access מדומים). שום דבר לא פורסם, אין Worker פעיל, לא נוצר ריפו נתונים, לא נגעתי ב-DNS, ב-Secrets או בהגדרות.**
הכתובת תהיה `https://magen-pm.<תת-הדומיין-של-החשבון-שלך>.workers.dev`. אני לא יודע את התת-דומיין ולא ממציא אותו; תראה אותו ב-Cloudflare → Workers & Pages.
המערכת פרטית רק אחרי שלב 6 (Access). עד אז ה-Worker עונה 401 לכל בקשה (כשל סגור), אבל **אל תשתף את הכתובת ואל תסמוך על הפרטיות לפני שלב 7**.

## 1. ריפו נתונים פרטי
1. ב-GitHub צור ריפו **Private** בשם `magen-pm-data` (בלי README).
2. אצלי (או אצלך): `python3 project-management/scripts/export_data_repo.py /tmp/magen-pm-data`, בדוק את התוכן, ואז `git init`, `git add .`, commit ו-push לריפו הפרטי (ענף `main`).
3. אם תרצה שאעדכן אותו: צרף אותו לסשן (add repo).

## 2. טוקן GitHub מוגבל
GitHub → Settings → Developer settings → Fine-grained tokens: גישה **רק** ל-`magen-pm-data`, הרשאה **Contents: Read and write** בלבד, תוקף קצר-בינוני. הטוקן נשמר רק כ-Secret של ה-Worker (שלב 4), לעולם לא ב-Git או בצ'אט.

## 3. פריסת ה-Worker (עדיין חסום לכולם)
```
cd project-management/worker
python3 build_assets.py
npx wrangler login
npx wrangler deploy
```
`wrangler deploy` מדפיס את הכתובת המדויקת. **שלח לי אותה לפני שמשתמשים בה.**

## 4. Secrets של ה-Worker (לא בקבצים)
```
npx wrangler secret put GITHUB_TOKEN              # הטוקן משלב 2
npx wrangler secret put CF_ACCESS_TEAM_DOMAIN     # <team>.cloudflareaccess.com
npx wrangler secret put CF_ACCESS_AUD             # מזהה ה-Application Audience (שלב 5)
npx wrangler secret put ALLOWED_EMAILS            # האימייל שלך (אפשר כמה, מופרדים בפסיק)
```
## 5–6. Cloudflare Access
Zero Trust → Access → Applications → Add → Self-hosted: דומיין `magen-pm.<account>.workers.dev`; Policy: Allow, Include → Emails → האימייל שלך; Login method: One-time PIN. העתק את ה-Application Audience (AUD) והשתמש בו בשלב 4 (ואז `wrangler deploy` שוב אם צריך).
*לא אימתתי* שהתוכנית החינמית של Access מספיקה בלי אמצעי תשלום, ולא את מגבלת המשתמשים; בדוק במסך ההרשמה. אם נדרש תשלום — עצור ודווח לי, לא נבחר בלי אישורך.

## 7. אימות פרטיות (חובה לפני שימוש)
ללא התחברות (חלון גלישה בסתר או מכונה אחרת):
```
python3 project-management/worker/verify_live.py https://<הכתובת>
```
חייב להדפיס `PASS`. ואז בדפדפן: כניסה → PIN במייל → האתר נפתח במצב עריכה; חלון בסתר נוסף חייב לקבל מסך כניסה.

## 8. אחרי ההקמה
- הנתונים בריפו הציבורי (`project-data/`) לא נמחקו. הסרתם (D-007/K-012) תתבצע רק באישורך.
- אל תפעיל GitHub Pages לאתר הזה.
- עבודת Claude: בתחילת משימה `pm_status.py`, ועדכונים דרך `pm_edit.py` (commit לריפו הנתונים). Claude לא מאשר ולא דוחה בשמך.

## אבטחה — סיכום
Access לפני ה-Worker + אימות JWT (חתימה, aud, iss, exp, רשימת אימיילים) על כל בקשה כולל קבצים סטטיים; כשל סגור; טוקן GitHub רק כ-Secret; CSRF; CSP; commit לכל שינוי עם הגנה מדריסה (409); שגיאות כלליות. מגבלות חינמיות (Workers 100k בקשות ליום ו-10ms CPU) נלקחו מהתיעוד; לא נבדקו על החשבון שלך.
