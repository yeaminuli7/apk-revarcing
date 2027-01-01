# AmdAndro4.iso এখানে রাখো

`AmdAndro4.iso` (2.1 GB) ফাইলটা এই ফোল্ডারে রাখলে বিশ্লেষণ করা যাবে:

```bash
python3 ../extract-and-analyze.py AmdAndro4.iso
```

**গুরুত্বপূর্ণ:** `.iso` ফাইলটা git-এ commit করা যাবে না (GitHub-এর 100 MB ফাইল লিমিট; রিপোর snapshot ক্যাপ ~128 MB) — তাই রুটের `.gitignore`-এ `*.iso` বাদ দেওয়া আছে। স্থায়ী/সেফ কপি থাকবে Google Drive ফোল্ডার `AmdAndro4-ISO-Archive`-এ (95 MB করে ভাগ করে, <100 MB upload লিমিটের কারণে) — বিস্তারিত ও ফোল্ডার লিংক `../ISO-MANIFEST.txt`-এ।
