# Rubi2Drive

یک برنامهٔ اندرویدی برای ارسال فایل به فضای ذخیره‌سازی مبتنی بر بازوی روبیکا و دریافت دوبارهٔ آن.

## ساخت APK

این پروژه از Android Gradle Plugin نسخهٔ 8.5.2 استفاده می‌کند و برای ساخت به JDK 17، Gradle 8.7 و Android SDK Platform 34 نیاز دارد.

با Push کردن پروژه به شاخهٔ `main` یا `master`، گردش‌کار GitHub Actions به‌طور خودکار نسخهٔ Debug را می‌سازد. فایل خروجی در مسیر زیر به ریپازیتوری اضافه می‌شود:

```text
apk/Rubi2Drive-debug.apk
```

همچنین APK به‌عنوان Artifact همان اجرای GitHub Actions قابل دریافت خواهد بود. برای اجرای دستی ساخت نیز از بخش Actions، گردش‌کار **Build Android APK** را اجرا کنید.

## ساخت محلی

پس از نصب پیش‌نیازها، از ریشهٔ پروژه اجرا کنید:

```bash
gradle --no-daemon assembleDebug
```

خروجی در `app/build/outputs/apk/debug/app-debug.apk` قرار می‌گیرد.
