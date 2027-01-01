# BalaSpeak 1.0.6 — নতুন আইকন সব জায়গায়

আপনার দেওয়া ছবিটাই এখন অ্যাপের একমাত্র আইকন-সোর্স:

```
design/balaspeak-icon-source.jpg      ← আপনি যেটা পাঠিয়েছেন
        │
        ├── mipmap-mdpi/ic_launcher.png        48px  (লঞ্চার, পুরোনো Android)
        ├── mipmap-hdpi/ic_launcher.png        72px
        ├── mipmap-xhdpi/ic_launcher.png       96px
        ├── mipmap-xxhdpi/ic_launcher.png     144px
        ├── mipmap-xxxhdpi/ic_launcher.png    192px
        ├── mipmap-*/ic_launcher_round.png    গোল আইকন (round icon)
        ├── drawable-nodpi/ic_launcher_foreground.png   Adaptive icon (Android 8+)
        ├── drawable/ic_launcher_background.xml         Adaptive background (#FD6744)
        ├── drawable-nodpi/ic_launcher_monochrome.png   থিমড আইকন / নোটিফিকেশন
        └── drawable-nodpi/balaspeak_logo.png           অ্যাপের ভেতরের লোগো
```

- **বাইরে (লঞ্চার):** Android 8+ এ adaptive icon — লঞ্চার নিজের শেপ (গোল/স্কয়ার্কল) দিয়ে
  কাটে, তাই হোম স্ক্রিন, অ্যাপ ড্রয়ার, রিসেন্ট, সেটিংস-এর অ্যাপ লিস্ট — সব জায়গায় একই ছবি।
  পুরোনো Android-এ ৫ ডেনসিটির বিটম্যাপ আর `roundIcon` ব্যবহার হয়।
- **ভেতরে:** হেডারের বাঁ দিকের লোগো এবং প্রথমবারের ওয়েলকাম স্ক্রিন — দুটোই এখন নতুন ছবি
  (`balaspeak_logo` রিসোর্সটা একই নামে রাখা হয়েছে, শুধু ভেক্টরের বদলে ছবি)।
- **স্ট্যাটাস বার:** নোটিফিকেশনের ছোট আইকন এখন সাদা সিলুয়েট (`ic_launcher_monochrome`) —
  রঙিন ছবি ছোট আইকনে দিলে সাদা blob দেখায়, তাই এটা আলাদা করে বানানো হয়েছে।
- **Android 12+ স্প্ল্যাশ স্ক্রিন:** ম্যানিফেস্টের আইকন থেকেই আসে, তাই সেখানেও নতুন ছবি।

সবগুলো ফাইল একই স্ক্রিপ্টে তৈরি হয়, তাই ভবিষ্যতে ছবি বদলাতে চাইলে শুধু
`design/balaspeak-icon-source.jpg` বদলে `python3 tools/make_icons_from_image.py` চালালেই হবে।
(পুরোনো ভেক্টর-জেনারেটর `tools/make_icons.py` আর ব্যবহার হয় না — ডিপ্রিকেটেড করে রাখা।)

jpg-এর সাদা কোণগুলো স্ক্রিপ্ট নিজেই ফ্লাড-ফিল করে কমলা রঙে ভরে দেয়, যাতে কোনো লঞ্চার
মাস্কে সাদা দাগ না দেখা যায়; আর স্পিচ-বাবল সাদাই থাকে (সেটা ছোঁয়া হয় না)।

versionCode `105`, versionName `1.0.6`, একই সাইনিং কী।
