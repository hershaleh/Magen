# מערכת ניהול הפרויקט של מגן

אתר סטטי בעברית (RTL, רספונסיבי) שמציג את מצב הפרויקט **מתוך קבצי הנתונים במאגר**. GitHub הוא מקור האמת; האתר קורא בלבד.

## מבנה
| נתיב | תפקיד |
|---|---|
| `project-data/*.json` | הנתונים המובנים (יכולות, בדיקות, סיכונים, החלטות, רעיוני מחקר, משימות, מכשירים…). נערכים בעריכת קובץ + commit. |
| `project-data/enums.json` | אוצר מילים סגור (מצבי מימוש/אימות וכו'). |
| `project-data/generated/` | נוצר אוטומטית מהקוד ומ-GitHub (`sync_code.py`, `sync_github.py`). לא עורכים ידנית. |
| `project-management/scripts/` | `validate.py`, `build.py`, `sync_code.py`, `sync_github.py` |
| `project-management/site/` | האתר (HTML/CSS/JS ללא תלויות) + `data/bundle.json` שנבנה |
| `project-management/tests/` | בדיקות: ולידטור (שליליות) ואתר (Chromium) |
| `docs/management/` | מודל נתונים, אפשרויות עריכה, מגבלות |

## הרצה מקומית
```bash
python3 project-management/scripts/build.py --sync   # מסנכרן קוד+GitHub, מאמת, בונה bundle
cd project-management/site && python3 -m http.server 8000
# פתחו http://localhost:8000
```
`--sync` מחייב `gh` מחובר או `GITHUB_TOKEN` (לקריאה בלבד) והוא אופציונלי; בלי חיבור נשמרת תמונת המצב הקודמת ותאריכה מוצג באתר.
אין צורך ב-Node. פתיחת `index.html` ישירות מהדיסק (`file://`) לא תעבוד (דפדפנים חוסמים fetch); יש להגיש בשרת.

## בדיקות
```bash
python3 project-management/scripts/validate.py
python3 project-management/tests/validate_test.py
python3 project-management/tests/site_test.py      # דורש playwright + chromium
```
ה-workflow `.github/workflows/pm-site.yml` מריץ את כולן ב-push (בלי סודות, בלי פרסום).

## פרסום
לא הופעל דבר. אפשרויות: (1) GitHub Pages מתיקיית `project-management/site` (בהגדרות המאגר, פעולה שלך); (2) כל אירוח סטטי. **המאגר ציבורי — פרסום האתר חושף את מודל האיומים והמחקר לכולם (ראו משימה K-012).** לאתר פרטי יש להעביר את `project-data/` ו-`project-management/` למאגר פרטי, והוא יקרא מהקוד של מגן דרך הסנכרון.

## איך מעדכנים
ראו `AGENTS.md` (לסוכנים) ו-`docs/management/edit-options.md` (אפשרויות עריכה מהאתר והתפשרויות).

## מצב חי ופרטי (הצעה מוכנה, לא פרוסה)
`worker/` (Cloudflare Worker + API), `site/edit.js` (עריכה), `scripts/pm_status.py|pm_edit.py|export_data_repo.py`. ארכיטקטורה: `docs/management/live-architecture.md`; צעדי הקמה שלך: `docs/management/live-setup.md`. בדיקות: `node --test worker/test/worker.test.mjs`, `tests/live_test.py`, `tests/agent_tools_test.py`.
