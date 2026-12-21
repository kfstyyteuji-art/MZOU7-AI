# MZOU/7 AI — أصول حقيقية مضمّنة (Assets)

تاريخ التنزيل والتحقق: 2026-12-21 (Asia/Amman). كل المكونات أدناه ملفات حقيقية
مفيدة وظيفياً، بتراخيص تسمح بإعادة التوزيع، منزّلة من مصادرها الرسمية أو
المستودعات المعلنة. لا يوجد أي حشو أو بايتات وهمية.

**المجموع قبل هذا الملف: 168,077,027 بايت = 168.08 MB (عشري) = 160.29 MiB.**
مع كود التطبيق الحالي (~0.28 MB) يقترب حجم الـAPK من ~168.4 MB **بشرط**
تخزين هذه الأصول دون ضغط داخل الـAPK (aapt2 `--no-compress` للامتدادات
`.bin/.onnx/.zip/.ttf` أو `androidResources.noCompress`)؛ الضغط الافتراضي
سيصغّر الحجم النهائي. بديل مستقبلي: Play Asset Delivery / حزمة أصول تُنزَّل
عند أول تشغيل مع التحقق من SHA-256 أدناه، فيبقى الـAPK الأساسي صغيراً.

## المكونات

| المكوّن | الملف | الحجم (بايت) | المصدر | الترخيص | الفائدة |
|---|---|---:|---|---|---|
| Whisper base متعدد اللغات q5_1 (ggml) | `models/stt/ggml-base-q5_1.bin` | 59,707,625 | https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin | MIT (OpenAI Whisper + whisper.cpp) | تعرّف صوت عربي/إنجليزي محلي دون إنترنت عبر whisper.cpp |
| Nabra-82M عربي فصيح INT8 (Kokoro/StyleTTS2، حزمة sherpa-onnx) | `models/tts/nabra-82m/model.int8.onnx` + `voices.bin` (522,240) + `tokens.txt` (697) | 83,715,150 | https://huggingface.co/marwanelamami/nabra-82m-sherpa-onnx (مشتق من oddadmix/Nabra-82M-v0.1، قاعدة hexgrad/Kokoro-82M) | Apache-2.0 (معلن في بطاقة النموذج، محفوظة في `licenses/README-nabra-82m-sherpa-onnx.md`) | نطق عربي عصبي محلي 24kHz دون اعتماد على Google TTS؛ يحتاج نصاً مشكّلاً + تحويل حروف لأصوات (espeak-ng `ar`) |
| libtashkeel (تشكيل عربي) | `models/tashkeel/libtashkeel.onnx` | 4,788,213 | https://raw.githubusercontent.com/mush42/libtashkeel/main/crates/core/data/ort/model.onnx | MIT | إضافة الحركات للنص العربي قبل النطق بـNabra، وتحسين قراءة الشاشة |
| Silero VAD | `models/vad/silero_vad.onnx` | 2,204,103 | https://raw.githubusercontent.com/snakers4/silero-vad/master/src/silero_vad/data/silero_vad.onnx | MIT | كشف بداية/نهاية الكلام: إيقاف الاستماع تلقائياً، تقطيع الأوامر، توفير بطارية |
| openWakeWord frontend | `models/wakeword/melspectrogram.onnx` (1,087,958) + `embedding_model.onnx` (1,326,578) | 2,414,536 | https://github.com/dscripka/openWakeWord/releases/download/v0.5.1/ | Apache-2.0 (المصنّفات الجاهزة CC-BY-NC-SA **لم** تُضمَّن) | واجهة استخراج خصائص كلمة النداء؛ يلزم تدريب مصنّف صغير خاص باسم المساعد فوقها |
| Vosk speaker identification | `models/speaker/vosk-model-spk-0.4.zip` | 13,869,103 | https://alphacephei.com/vosk/models/vosk-model-spk-0.4.zip | Apache-2.0 (صفحة نماذج Vosk الرسمية) | بصمة صوت/تمييز متحدث (x-vector) للتعرف على صوت المستخدم |
| خط Cairo متغير (واجهة) | `fonts/Cairo[slnt,wght].ttf` | 599,548 | https://raw.githubusercontent.com/google/fonts/main/ofl/cairo/ | SIL OFL 1.1 | خط واجهة عربي/لاتيني بأوزان 200–1000 |
| خط Noto Naskh Arabic متغير | `fonts/NotoNaskhArabic[wght].ttf` | 307,592 | https://raw.githubusercontent.com/google/fonts/main/ofl/notonaskharabic/ | SIL OFL 1.1 | نصوص عربية طويلة مقروءة |
| خط Amiri | `fonts/Amiri-Regular.ttf` | 431,116 | https://raw.githubusercontent.com/google/fonts/main/ofl/amiri/ | SIL OFL 1.1 | نصوص كلاسيكية/مشكّلة بجودة طباعية |
| نصوص التراخيص | `licenses/` (9 ملفات) | 40,041 | مستودعات كل مكوّن | — | الامتثال لشروط MIT/Apache/OFL (إرفاق النص) |

## بصمات SHA-256 (تحقق 2026-12-21)

```
422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898  models/stt/ggml-base-q5_1.bin
c7d97415185e473be829a35d8db1c33f5a93a8dca2469c27d1a79afc97379aad  models/tts/nabra-82m/model.int8.onnx
129d447a7c9bdce1d5b6cb5ecb789bbfd9f427b7775131a97dfa5638583b3b92  models/tts/nabra-82m/voices.bin
edfe98c9dd03d52ed8bd8d3cd906e32983cccd4e53b3ebc38f0bd4911276549d  models/tts/nabra-82m/tokens.txt
52c40d42ca094ff9ff07a091d0a1eafd7baa5cf2388e60a9cc89bacd8e5e955f  models/tashkeel/libtashkeel.onnx
f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31  models/vad/silero_vad.onnx
ba2b0e0f8b7b875369a2c89cb13360ff53bac436f2895cced9f479fa65eb176f  models/wakeword/melspectrogram.onnx
70d164290c1d095d1d4ee149bc5e00543250a7316b59f31d056cff7bd3075c1f  models/wakeword/embedding_model.onnx
a74d8f51144484813e16af689bb0f916b7a111e2347f467c4933c1166097b5a7  models/speaker/vosk-model-spk-0.4.zip
667c987182391c91f4e57a2f455b1794fb5e3ee6ca4ef3383e86bb690fa9c964  fonts/Cairo[slnt,wght].ttf
67b5a525a661b607971fbd3f96a81b89d3a768e74534fca84f18ac97e6fab72f  fonts/NotoNaskhArabic[wght].ttf
ab391c4147d054c48976e98322ad0eefe1427aa0e0502a12a4c75d80a70cfcd7  fonts/Amiri-Regular.ttf
```

بصمة Whisper تطابق المنشورة رسمياً لحجم 59,707,625 بايت، وبصمة libtashkeel
تطابق المنشورة من مشروع mush42. سلامة الأرشيف: `unzip -t` على نموذج Vosk
ناجح (6 ملفات، المحتوى المفكوك 15,001,021 بايت). ملفات ONNX الخمسة اجتازت
فحص بنية protobuf كاملة (IR 7–8). الخطوط TTF سليمة التوقيع والجداول.
لم يُشغَّل أي نموذج استدلالياً في هذه المهمة (لا كود عُدّل)؛ التشغيل يحتاج
مكتبات أصلية لاحقاً: whisper.cpp، وsherpa-onnx/ONNX Runtime، وespeak-ng
لتحويل الحروف إلى أصوات قبل Nabra (GPL-3.0 — يُراعى عند الدمج)، ومصنّف
كلمة نداء مدرّب فوق واجهة openWakeWord.

## مرشحون فُحصوا ولم يُضمَّنوا

- **Piper `ar_JO-kareem-medium`** (63,201,294 بايت، rhasspy/piper-voices):
  ترخيص بيانات تدريبه (arabicttstrain) غير معلن، ومضبوط من صوت lessac
  المقيّد بحثياً/غير تجاري؛ مشروع Piper نفسه يعلن أنه لا يمنح ترخيصاً
  للأصوات. استُبعد لعدم وضوح الترخيص واستُبدل بـNabra Apache-2.0.
- **Vosk عربي صغير فصيح**: غير موجود في القائمة الرسمية؛ الأقرب
  `vosk-model-small-ar-tn-0.1-linto` تونسي 158M (Apache-2.0) و
  `vosk-model-ar-mgb2-0.4` بحجم 318M — كلاهما يلتهم الميزانية وحده،
  والتونسي غير مناسب للهجة المستخدم. Whisper base يغطي الفصحى واللهجات.
- **Whisper tiny/base الكاملان** (77.7MB / 147.95MB، MIT): متاحان، لكن
  base-q5_1 يعطي جودة base بحجم أصغر يفسح مكاناً للنطق العربي.
- **مصنّفات openWakeWord الجاهزة** (hey_jarvis إلخ): CC-BY-NC-SA 4.0
  غير تجارية — استُبعدت، وبقيت الواجهة Apache-2.0 فقط.
