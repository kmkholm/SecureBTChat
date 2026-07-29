# 🔐 SecureBT Chat — محادثة آمنة

**End-to-end encrypted chat & voice calls over Bluetooth or Wi-Fi. No internet. No servers. No accounts.**

**محادثة ومكالمات مشفّرة من طرف إلى طرف عبر البلوتوث أو الواي فاي — بدون إنترنت، بدون خوادم، بدون حسابات.**

![version](https://img.shields.io/badge/version-2.0-brightgreen) ![platform](https://img.shields.io/badge/Android-8.0%2B-3ddc84) ![license](https://img.shields.io/badge/license-All%20rights%20reserved-lightgrey)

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

## 📸 Screenshots | لقطات الشاشة

<table>
  <tr>
    <td align="center"><img src="screenshots/home-dark.png" width="230"><br><sub>Home — Bluetooth &amp; Wi-Fi sections (dark)</sub></td>
    <td align="center"><img src="screenshots/home-light.png" width="230"><br><sub>Home (light)</sub></td>
    <td align="center"><img src="screenshots/chat-connected.png" width="230"><br><sub>Encrypted session + safety code</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="screenshots/chat-read-receipts.png" width="230"><br><sub>Read receipts (blue double-tick)</sub></td>
    <td align="center"><img src="screenshots/settings.png" width="230"><br><sub>Settings — auto-delete &amp; app lock</sub></td>
    <td align="center"><img src="screenshots/app-lock.png" width="230"><br><sub>App lock (PIN) on launch</sub></td>
  </tr>
</table>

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

Or open the project in **Android Studio** and press Run. A ready-to-install APK is also attached to each [release](../../releases).

## 🚀 Usage | طريقة الاستخدام

The home screen groups connections into **Bluetooth** and **Wi-Fi** sections. Pick either — every feature works the same over both. | تنقسم الشاشة الرئيسية إلى قسمَي **بلوتوث** و**واي فاي**، وكل الميزات تعمل بنفس الطريقة على الاثنين.

**Over Bluetooth | عبر البلوتوث**
1. Pair the devices in Android Bluetooth settings. | اقرن الأجهزة من إعدادات بلوتوث أندرويد.
2. Host taps **Host room**; guests tap **Scan** → the host device. | المضيف يضغط **إنشاء غرفة**، والضيوف **بحث** ← جهاز المضيف.

**Over Wi-Fi / hotspot | عبر الواي فاي / نقطة الاتصال**
1. Put both devices on the same Wi-Fi, or have the host tap **Create hotspot**. | ضع الجهازين على نفس الشبكة، أو اجعل المضيف يضغط **إنشاء نقطة اتصال**.
2. Host taps **Host over Wi-Fi** — a **QR code** appears. | المضيف يضغط **استضافة عبر واي فاي** فيظهر **رمز QR**.
3. Guests tap **Join over Wi-Fi** → **Scan QR code** (or search / enter IP). | الضيوف يضغطون **انضمام عبر واي فاي** ← **مسح رمز QR** (أو بحث / إدخال IP).

**Then, on any connection | بعد الاتصال**
- Compare the **safety code** on both screens — if identical, the link is authentic. | قارن **رمز الأمان** على الشاشتين، فإن تطابق فالاتصال موثوق.
- Tap the 📞 icon to start an **encrypted voice call**; blue double-ticks mean your message was **read**. | اضغط 📞 لبدء **مكالمة صوتية مشفّرة**، والعلامتان الزرقاوان تعنيان أن رسالتك **قُرئت**.

## ⚙️ Settings & security | الإعدادات والأمان

Open the ⋮ menu → **Settings**: | من قائمة ⋮ ← **الإعدادات**:
- **App lock (PIN)** — a checkbox that gates every launch; disabling it requires the PIN. | **قفل التطبيق (PIN)** — مربع اختيار يحمي كل فتح، وإلغاؤه يتطلب الرمز.
- **Auto-delete messages** — off / 1 minute / 1 hour / 1 day / 1 week. | **حذف تلقائي للرسائل**.
- Display name, language (Arabic/English), theme, and encrypted chat history. | الاسم الظاهر واللغة والمظهر وسجل المحادثات المشفّر.
- Long-press a saved chat to **lock it with its own password** or delete it. | اضغط مطولاً على محادثة محفوظة **لقفلها بكلمة مرور خاصة** أو حذفها.

## 👨‍💻 Author | المطوّر

**Dr. Mohammed Tawfik — د. محمد توفيق**
📧 kmkhol01@gmail.com

## 📄 License | الرخصة

Copyright © 2026 Dr. Mohammed Tawfik. All rights reserved.
