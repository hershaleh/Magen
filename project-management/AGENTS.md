# הוראות לסוכנים (Claude, Antigravity ואחרים) לעדכון מערכת הניהול

1. **המאגר הוא מקור האמת.** עורכים רק `project-data/*.json` (לא `generated/`, לא `site/data/bundle.json`).
2. אחרי כל עריכה: `python3 project-management/scripts/build.py` (מאמת + בונה). commit כולל את `bundle.json`. הוולידטור חוסם עריכה שמפרה כללי יושרה.
3. **אין להמציא נתונים.** מקור חסר מתועד כחסר (`sources.json`), לא מושלם בניחוש.
4. **שני צירים נפרדים:** `implementation.state` ו-`verification.achieved`. כללים:
   - CI ירוק = `ci_passed` בלבד, לעולם לא `device_tested`.
   - `device_tested`/`multi_device_verified` מותרים רק אם קיים מכשיר `kind: real` ב-`devices.json` שבדק את היכולת (הוולידטור אוכף). `emulator_tested` דורש רשומת אמולטור.
   - דיווח של סוכן אינו ראיה: מקור `agent_report` אינו יכול להיות `independently_verified`.
   - מה שלא אומת נרשם ב-`not_verified`.
5. **הצעה ≠ החלטה.** רעיון חדש נכנס ל-`ideas.json` עם `decision.status: "pending"` ו-`recommendation` (עמדת הסוכן). רק המשתמש מעביר ל-`approved` (עם `approved_by` ו-`date`). אין להוסיף רעיון לתכנית/ליכולות בלי אישור.
6. מזהים יציבים ולא ממוחזרים (F-, A-, K-, R-, D-, TS-, DV-, S-, M-, C-). רעיון כפול מסומן `duplicate_of`, לא נמחק.
7. אין למחוק מידע קיים בלי אישור; שינוי ערך = commit עם הסבר (ההיסטוריה ב-git היא יומן השינויים).
8. אין סודות בנתונים (הוולידטור סורק דפוסים נפוצים). אין מתכוני עקיפה בפירוט תפעולי: המאגר ציבורי.
9. עדכון תמונת מצב GitHub/קוד: `build.py --sync` — קריאה בלבד.
10. עבודה בענף נפרד; מיזוג ל-main רק באישור המשתמש אחרי CI ירוק.
