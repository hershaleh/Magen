# שלב 9.1 — נקודה 3: שחרור AccessibilityNodeInfo

- לפני התיקון רק `scanVideo` שחרר צמתים. שאר הסריקות (`pageTitles`, `scanWeb`, `hasInstallAction`, `collectInstallerNodes`, `collect`, קריאות `rootInActiveWindow`, וגם `ScreenGuard.snapshot`) לא שחררו.
- ב-API 23–32 צומת שלא שוחרר אינו דליפה קבועה, אלא מפסיד החזרה למאגר ויוצר עומס GC. ב-API 33+ `recycle()` מיושן ואינו עושה דבר.
- התיקון: `eachChild` (שחרור ב-`finally`, גם ביציאה מוקדמת/חריגה), `rootPackage()`, ושחרור השורש ב-`finally`; רק ל-API < 33. ללא שינוי שרשור והתנהגות.
- הסריקות חסומות (500–900 צמתים, עומק 22–28; `scanVideo` כל 600ms, `scanWeb` כל 400ms).
- בדיקות: `NodeReleaseTest`.
