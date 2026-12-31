# magen-pm-data (PRIVATE)

נתוני מערכת הניהול של Magen. **הריפו הזה חייב להישאר פרטי.** אין כאן קוד אפליקציה וסודות.
- `project-data/*.json` — מקור האמת. נערך מהאתר הפרטי (דרך ה-Worker, commit לכל שינוי) או ע"י Claude (`pm_edit.py`).
- `project-data/activity/YYYY-MM.jsonl` — יומן פעילות (מי/מה/מתי/קודם/חדש).
- ה-CI בודק את הנתונים בעזרת הוולידטור מהריפו הציבורי.
