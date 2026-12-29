# מודל הנתונים של מערכת הניהול

כל הקבצים ב-`project-data/` הם JSON עם מזהים יציבים. הקשרים בין ישויות הם מזהים (נבדקים על ידי `validate.py`).

| ישות | קובץ | מזהה | קישורים |
|---|---|---|---|
| יכולת | features.json | F-nnn | → קוד (נתיבים), בדיקות TS, מסמכים, Issues, סיכונים R, החלטות D, משימות K, תלות F, מקורות S |
| סוויטת בדיקות | tests.json | TS-… | → קבצים, יכולות מכוסות, תוצאות (ריצת CI, commit, מכשיר DV) |
| סיכון | risks.json | R-nnn | → יכולות, מקורות, ראיות |
| החלטה | decisions.json | D-nnn | → יכולות, מקורות; `status` + `approved_by` |
| רעיון מחקר | ideas.json | A-nnn | → מקור S + מיקום מדויק, חפיפה ליכולות F, תלויות, `code_probes` |
| מקור | sources.json | S-nnn | רמת אמינות (`verified_repo` … `agent_report`), `independently_verified` |
| משימה | tasks.json | K-… | → יכולות, Issues, סיכונים, החלטות; `awaiting_user` + הסבר |
| אבן דרך | roadmap.json | M-nn | → משימות |
| רכיב | components.json | C-… | → סיכונים |
| מכשיר/סביבה | devices.json | DV-nnn | `kind: real|emulator`, יכולות שנבדקו |

## שני צירי מצב נפרדים
- **מימוש:** idea → research → designing → ready → in_progress → implemented (| deprecated).
- **אימות (מצטבר, לא ליניארי):** not_tested, unit_passed, integration_passed, ci_passed, emulator_tested, device_tested, multi_device_verified; דגלים נפרדים: partial, failed.
  CI ירוק אינו מכשיר אמיתי; קומפילציה אינה פעולה; יחידה אינה אינטגרציה; מכשיר אחד אינו כל היצרנים; דיווח סוכן אינו ראיה.

## סיווג יכולת/רעיון
essential, important, advanced, experimental, high_risk, unsupported, deferred, out_of_scope, עם נימוק. לרעיונות זו **המלצה** בלבד (`recommendation`); ההחלטה ב-`decision` נשארת `pending` עד שהמשתמש מכריע.

## נתונים שנוצרים אוטומטית (`generated/`)
`code.json` (קבצי מקור), `tests-inventory.json` (ספירת @Test), `probes.json` (חיפוש טקסטואלי של API שרעיון מסתמך עליו; "נמצא" ≠ "עובד"), `changelog.json` (git log), `github.json` (Issues, PRs, ריצות CI, שחרורים; קריאה בלבד).

## כללי הוולידטור (נבדקים ב-`validate_test.py`)
מזהים ייחודיים ותקינים; ערכים סגורים; כל קישור וכל נתיב קיימים; יכולת שלא מומשה לא יכולה לטעון אימות; `device_tested` רק עם מכשיר אמיתי; `ci_passed` רק עם סוויטה שמכסה; מקור סוכן לא "מאומת"; החלטה/רעיון מאושרים דורשים מאשר ותאריך; ללא דפוסי סודות.

## מנגנון סנכרון
GitHub הוא האמת. האתר לא כותב. עדכון = commit לקבצים; `build.py` בונה bundle יחיד; שינויים מקבילים נפתרים בגיט (קבצי JSON מעוצבים לשורה-שורה כדי שמיזוג יהיה קריא), מזהים מונעים כפילויות, ובכל תמונת מצב מופיעים מקור ותאריך סנכרון.

## תמיכה בהחלטות וסקירת רעיונות (נוסף ב-2026-12-29)
- **`ideas[].review`**: `category` (8 קטגוריות), `benefit`, `complexity`/`risk`/`importance` (low/medium/high), `exists` (`none|partial|full` + איפה + יכולות קשורות + קבצים שנמצאו בחיפוש טקסטואלי), `advice` (`approve|hold|reject|already_exists|duplicate`) + `advice_reason`. `advice` היא המלצת סוכן; `decision.status` נשאר `pending` עד שהמשתמש מכריע.
- כללי ולידציה: רעיון בסיכון גבוה אינו יכול לקבל `approve`; `already_exists` רק כש-`exists.status=full`; כפילות חייבת `duplicate_of`.
- **`decisions[].support`** לכל החלטה פתוחה: מה להחליט, למה חשוב, אפשרויות (יתרונות/חסרונות), מה אם נדחה, המלצה מנומקת, ומשימות שהיא חוסמת. החלטות שאושרו לא נוגעים בהן.
- **`tasks[]`**: `needs_device`, `needs_decision`, `can_defer`, `depends_on` — מזינים את מסך "תעדוף והחלטות".
- **`work-order.json`**: סדר עבודה מוצע (`agent_proposal`; הוולידטור אוסר סטטוס `approved` בלי החלטה נפרדת).
- באתר, "טיוטה אישית" בכרטיס רעיון נשמרת רק ב-localStorage של הדפדפן ואינה משנה נתונים; אפשר להעתיק אותה כ-JSON ולהעביר לסוכן עם הוראה מפורשת.
