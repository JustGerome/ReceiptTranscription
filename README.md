# Receipt Transcription

Android app that reads **Date, SI number and Amount** from photos of sales-invoice receipts
(e.g. Petron "SALES INVOICE" slips) and keeps them in a list you can export to Excel.

- **Scan receipt**: take a photo; on-device text recognition (Google ML Kit, works offline) fills in the fields.
- **From gallery**: pick many photos at once; each one is read and shown for you to check before saving.
- Sideways photos are fine: the app tries each rotation.
- Duplicate SI numbers are flagged in red, and warned about before saving.
- Running total and receipt count at the top.
- **Export** (⋮ menu) to Excel (.xlsx) or CSV, then share to Drive, Gmail, Messenger, etc.
- Tap a row to edit or delete it. Data stays on the phone.

## Download the APK

Every push to `main` builds the app on GitHub:

1. Open the **Actions** tab → latest **Build APK** run.
2. Under **Artifacts**, download `ReceiptTranscription-apk` (you need to be signed in to GitHub).
3. Unzip it and copy `app-release.apk` to your phone, open it and allow "Install unknown apps".

Requires Android 7.0 or newer.

The release APK is signed with a debug key so it installs directly. Before publishing on Google Play,
create your own keystore and set it in `app/build.gradle.kts`.

## Tests

- `ReceiptParserTest`, `ExporterTest`: run on every build (`./gradlew testDebugUnitTest`).
- `OcrAccuracyTest`: runs the real OCR on an Android emulator in the `device-test` job.
  To measure accuracy on your own photos locally, put them in `app/src/androidTest/assets/receipts/`
  with an `expected.csv` (`n,date,si,amount,file`). That folder is git-ignored.


## Chrome extension: Receipt Filler for Beneficios

`extension/` fills the Beneficios **File Receipts** table from the app's export.

1. In the app: ⋮ → **Export period to Excel** (or CSV) and send the file to your computer.
2. Install the extension: download `ReceiptFiller-Chrome.zip` from the
   [latest release](https://github.com/JustGerome/ReceiptTranscription/releases/latest), unzip it,
   open `chrome://extensions`, turn on **Developer mode**, click **Load unpacked**, pick the folder.
3. Open Beneficios → your benefit → **File Receipts**, click the extension icon, choose the file.
4. Untick any receipt you don't want, check the total against your balance, click **Fill**.
5. Review the table and press **SUBMIT** yourself. The extension never submits.

It remembers which SIs it has filled, so a receipt is flagged if you try to file it twice.
Works in Chrome, Edge and Brave (version 116+).
