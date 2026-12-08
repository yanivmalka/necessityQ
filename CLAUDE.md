@CLAUDE.shared.md

# הנחיות לעבודה במאגר

## אחרי מיזוג ל-main: בניית APK
- אחרי כל מיזוג של שינויים באפליקציה (`app/`, `domain/`) ל-`main`, מחכים שההרצה של "Android CI/CD" על `main` תסתיים בהצלחה, ואז מפעילים ידנית את בניית ה-APK: workflow "Build APK" (`build-apk.yml`), `workflow_dispatch`, על `main`.
- בודקים את תוצאת הבנייה. אם היא נכשלת (קומפילציה או lint) — מתקנים בענף חדש מ-`main`, ממזגים ומריצים שוב.
- הבנייה מריצה רק את בדיקות ה-lint הקריטיות (lintVital). דוח lint מלא: מסמנים `full_lint` בהפעלה (כדקה נוספת).

## גרסאות (מסלול ב-`ROADMAP.md`)
- שם הגרסה הוא `major.minor.N`. כשמספר שמאלי עולה, המספרים מימינו **מתאפסים** (`0.2.7` ← `0.3.0`). `versionCode` (מספר ההרצה ועוד 200) ממשיך לעלות תמיד.
- `version.txt` בשורש: שורה 1 = שורת הגרסה (`0.2`), שורה 2 = מספר הבנייה (`versionCode`) שבו השורה התחילה. `N` = `versionCode` פחות השורה השנייה. מקור יחיד ל-`versionName` ולתג (`v0.2.N-b<versionCode>`).
- **כשהגרסה משתנה** (סיימנו גרסה ב-`ROADMAP.md`, למשל 0.3): מעדכנים את `version.txt` (שורה 1 = `0.3`, שורה 2 = ה-`versionCode` של הבנייה האחרונה שפורסמה), ואת "נקודת מוצא" ב-`ROADMAP.md`. לפני בנייה בודקים שהקובץ משקף את הגרסה הנוכחית.
- **בדיקות שלא בוצעו לא חוסמות מעבר גרסה (הוחלט):** הגרסה נקבעת לפי העבודה שנבנית בפועל. בדיקה ידנית שלא נעשתה עוברת לגרסה הבאה. מזכירים מדי פעם אילו בדיקות פתוחות, בלי להציג אותן כחסם.
- לא מעלים ל-`1.0.0` לפני שכל התנאים ב-`ROADMAP.md` התקיימו.

## באגים
- באג מדווח נכנס לפני כל משימה אחרת, בכל גרסה. מתעדים אותו כ-Issue עם התווית `bug` (תבנית ב-`.github/ISSUE_TEMPLATE/bug.md`), ועדיפות: `p1` (שובר פעולה עיקרית או מאבד נתונים), `p2` (מפריע, יש עקיפה), `p3` (קוסמטי). מטפלים לפי הסדר p1, p2, p3.
- התיקון בענף נפרד מ-`main`, עם `Fixes #N` בהודעה או ב-PR, ועם בדיקת רגרסיה (נכשלת בלי התיקון ועוברת איתו). כשאי אפשר לכתוב בדיקה אוטומטית, מתעדים ב-Issue צעדי בדיקה ידנית.
- אחרי המיזוג ובניית ה-APK, הבאג מסומן `לאימות` עד שהמשתמש מאשר שהתיקון עובד, ורק אז נסגר.

## סמלים (Material icons)
- אין תלות ב-`material-icons-extended`: R8 עבר על אלפי הסמלים שבה בכל בנייה, וזה האט אותה בדקות. הסמלים שבשימוש נמצאים ב-`app/src/main/kotlin/app/necessityq/ui/icons/Icons.kt`, שנוצר על ידי `tools/material_icons.py`, ואין לערוך אותו ידנית.
- סמל חדש: כותבים בקוד `Icons.Default.Name` (או `Icons.AutoMirrored.Filled.Name`) עם `import app.necessityq.ui.icons.Icons`, ומריצים את הסקריפט (ההוראות בראש הקובץ). בלי הרצה הקומפילציה נכשלת.
- מספר הגרסה (`versionCode`, תג `v<גרסה>.N-b<versionCode>`) הוא מספר ההרצה של "Build APK" ועוד 200. לא מעבירים את הבנייה ל-workflow אחר בלי לשמור שהמספר ימשיך לעלות.
- שינוי בתיעוד בלבד (README, WISHLIST, הקובץ הזה) לא מצריך בנייה.

## מחירים
- לפני שינוי בקליטת המחירים (`firebase/functions/src`) או בחישובי המחיר בדומיין (`Prices.kt`, `Produce.kt`, `PriceCompare.kt`) קוראים את `docs/price-feeds-lessons.md`: תקלות ידועות בקבצי שקיפות המחירים, והפערים הפתוחים בריפו.

## סביבת ענן
- בסשן ענן אין גישה ל-`dl.google.com`, ולכן אי אפשר לקמפל את מודול האפליקציה. את בדיקות `domain` אפשר להריץ (JDK 17), וה-APK נבנה ב-Actions.

## Git identity

All commits in this repository must be authored and committed as:

    Yaniv Malka <178382401+yanivmalka@users.noreply.github.com>

Before the first commit in any session, run:

    git config user.name "Yaniv Malka"
    git config user.email "178382401+yanivmalka@users.noreply.github.com"

Never use `yaniv@users.noreply.github.com` (it belongs to an unrelated GitHub user) or placeholder emails such as `you@example.com`.
