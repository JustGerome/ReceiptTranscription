`receipts.tar.gz.enc`: the real receipt photos used by `OcrAccuracyTest.realReceiptPhotos`,
encrypted (AES-256, openssl `-pbkdf2 -iter 200000`). CI decrypts them with the `RECEIPTS_KEY`
repository secret. Without the key this file is unreadable; the test is skipped.
