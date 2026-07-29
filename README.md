# 🔐 SecureBT Chat — محادثة آمنة

**End-to-end encrypted chat over Bluetooth. No internet. No servers. No accounts.**

**محادثة مشفّرة من طرف إلى طرف عبر البلوتوث — بدون إنترنت، بدون خوادم، بدون حسابات.**

---

## ✨ Features | المميزات

| Feature | الميزة |
|---|---|
| End-to-end encryption (ECDH P-256 + AES-256-GCM) | تشفير من طرف إلى طرف |
| **Two transports: Bluetooth OR Wi-Fi / hotspot** | نقل عبر البلوتوث أو الواي فاي / نقطة اتصال |
| **QR-code connect over Wi-Fi** | اتصال بمسح رمز QR عبر الواي فاي |
| **Encrypted voice calls** | مكالمات صوتية مشفّرة |
| **Read receipts (blue double-tick) + presence** | إشعارات القراءة (علامتان زرقاوان) وحالة الاتصال |
| Group rooms — one host, multiple devices | غرف جماعية — مضيف واحد وعدة أجهزة |
| Text, images, files (up to 10 MB) | رسائل نصية وصور وملفات حتى 10 ميجابايت |
| Voice messages with in-chat playback | رسائل صوتية مع تشغيل داخل المحادثة |
| Delete for me / **Delete for everyone** | حذف عندي / **حذف عند الجميع** |
| Forward messages | إعادة توجيه الرسائل |
| Auto-delete timer (1 min / 1 h / 1 day / 1 week) | حذف تلقائي للرسائل بعد مدة |
| **App lock + per-conversation password** | قفل التطبيق وكلمة مرور لكل محادثة |
| Encrypted local history (Android Keystore) | سجل محادثات مشفّر محلياً |
| Safety codes to detect man-in-the-middle | رموز أمان لكشف هجوم الوسيط |
| Arabic / English, light & dark themes | عربي / إنجليزي مع مظهر فاتح وداكن |

## 🛡️ Security Design | التصميم الأمني

- **Key exchange:** ephemeral ECDH (P-256) per session — keys never travel over the air.
- **Message encryption:** AES-256-GCM with a fresh key per message derived from an HKDF-SHA256 symmetric ratchet (**forward secrecy**).
- **Replay protection:** strictly increasing sequence numbers bound as authenticated data.
- **MITM detection:** both devices display a short **safety code** — if the codes match, the link is authentic.
- **At-rest encryption:** chat history is encrypted with a hardware-backed **Android Keystore** AES-256 key.
- **Group rooms:** star topology — the host re-encrypts per link; plaintext never touches the radio.
- **Voice calls:** live audio is captured, encrypted frame-by-frame with the same session keys, and never leaves the device in the clear.
- **Transport-agnostic:** the exact same encryption and safety-code verification run whether the link is Bluetooth RFCOMM or TCP over Wi-Fi/hotspot. The QR code only carries the host IP/port — it never weakens the key exchange.

> ⚠️ No system is 100% secure. This app uses modern, widely-trusted primitives, but the weakest link is always the device itself.

## 📱 Requirements | المتطلبات

- Android 8.0 (API 26) or newer
- Bluetooth (Classic / RFCOMM) and/or Wi-Fi
- Microphone (for voice messages & calls) and camera (for QR scanning) — optional

## 🔧 Build | البناء

```bash
# Windows
gradlew.bat :app:assembleDebug

# Linux / macOS
./gradlew :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

Or open the project in **Android Studio** and press Run.

## 🚀 Usage | طريقة الاستخدام

1. Install the app on two or more devices and pair them via Bluetooth. | ثبّت التطبيق على جهازين أو أكثر واقرنهما عبر البلوتوث.
2. On one device tap **Host room**. | على الجهاز الأول اضغط **إنشاء غرفة**.
3. On the others tap **Scan**, then tap the host device. | على الأجهزة الأخرى اضغط **بحث** ثم اختر جهاز المضيف.
4. Compare the **safety code** on both screens — if identical, chat securely. | قارن **رمز الأمان** على الشاشتين — إذا تطابق فالاتصال آمن.

## 👨‍💻 Author | المطوّر

**Dr. Mohammed Tawfik — د. محمد توفيق**
📧 kmkhol01@gmail.com

## 📄 License | الرخصة

Copyright © 2026 Dr. Mohammed Tawfik. All rights reserved.
