# Backend setup

1. Create a private Google Sheet with the layout below. Use a synthetic workbook for initial testing.
2. Create a standalone Apps Script project and a standard Google Cloud project. Enable the **Apps Script API** and **Google Sheets API** in the Cloud project and link Apps Script to it. Copy the JavaScript files and manifest from this directory into Apps Script, or use Clasp with a local `.clasp.json` pointing to your new script.
3. In Google Auth Platform, register the Android OAuth client with application ID `com.osherdofek.nutritiondashboard` and the SHA-1 fingerprint of **your** installed APK. Run `gradlew.bat :app:signingReport` from `android-app/` to get the fingerprint. For an External app in Testing, add only the account that owns the workbook. Configure the scopes declared in [appsscript.json](appsscript.json).
4. Set `NUTRITION_ANDROID_OWNER` to the owner's Google account email and `NUTRITION_ANDROID_SHEET_ID` to the workbook ID in **Apps Script → Project Settings → Script properties**.
5. Deploy an **API Executable** with access set to **Only myself**. Paste its deployment ID into the app's settings and sign in as the owner. Check the dashboard before submitting a test entry. [Google's API Executable guide](https://developers.google.com/apps-script/api/how-tos/execute)
6. To enable text and photo analysis, set `OPENAI_API_KEY` in Script properties. Optional properties are `NUTRITION_ANDROID_MODEL` and `NUTRITION_ANDROID_AI_LIMIT`.

## Workbook layout

The backend expects the following sheet names and row-four headers. Dates in column A should be actual Sheets dates displayed as `dd/MM/yyyy`. Sheet timezone should match the Apps Script manifest.

| Tab | Required headers and cells |
| --- | --- |
| `סיכום יומי` | A–H in row 4 are `תאריך`, `משקל (ק״ג)`, `קלוריות`, `חלבון (ג׳)`, `שומן (ג׳)`, `יעד קלוריות`, `יעד חלבון`, `יעד שומן`. L4 is `אימון (דקות)`. Create one summary row per date from row 5 onward and use formulas to total the food log in C–E. |
| `יומן אכילה` | A–G in row 4 are `תאריך`, `מאכל / משקה`, `כמות`, `קלוריות`, `חלבון (ג׳)`, `שומן (ג׳)`, `הערות / בסיס החישוב`. Food entries are appended here. |
| `יעדים ומתכון` | A4 is `מדד`. A5–A7 contain `קלוריות`, `חלבון (ג׳)`, and `שומן (ג׳)`. B–C contain the corresponding minimum and maximum goals. The app can read an optional preset recipe and barcode product from this sheet. |
