/* ============================================================
   المندوب — كل الحسابات والبيانات على الفون (localStorage)
   ============================================================ */
(function () {
  'use strict';

  var STORE = 'mandoub.v1';
  /* ترقيم الإصدارات: الرقم الأخير من 0 لـ9 وبس، وبعد 9 يزيد اللي قبله ويبدأ من 0
     مثال: 1.3.0 ← 1.3.9 ← 1.4.0. الـ BUILD (versionCode) بيزيد واحد كل بناء. */
  var VERSION = '1.5.0';
  var BUILD = 36;
  /* كل نسخة بليستة اللي اتضاف فيها — الشاشة بتقرا منها */
  var CHANGELOG = [
    { v: '1.5.0', d: '30 ديسمبر 2026', items: [
      'الأرقام (البوليصة والقيمة والعدد والتليفون) بقت بتتقرا بمحرك جوجل اللي جوه التطبيق — أدق بكتير في الأرقام المطبوعة',
      'أي خانة ماتعديش قاعدتها بتتعلم أحمر و«استخدم القيم دي» بتوقف لحد ما تصلّحها — مفيش رقم غلط بيتحفظ وهو ساكت',
      'المنطقة مابقتش تقبل كلمة من الشارع (شارع/عقار/قطعه) — دي كانت بتتلزق في المنطقة والاسم',
      'دوس على سطر «الإصدار» في «عن التطبيق» ينسخلك آخر قراءة كاملة (للدعم)'
    ]},
    { v: '1.4.9', d: '30 ديسمبر 2026', items: [
      'القارئ بيقص الورقة الأول: أي حاجة برة الورقة (الترابيزة أو الإيد أو الضلمة) مابتتحسبش، وده اللي كان بيقص آخر أرقام البوليصة',
      'أعمدة البوليصة والقيمة والعدد بقت متثبتة على الأرقام نفسها مش على تخمين عرض الخانة',
      'البوليصة لو مطلعتش ١٢ رقم بتتقرا تاني بخانة أوسع — مش بتتحفظ ١١',
      'التليفون مبيتاخدش غير من خانة التليفون، ومش من العنوان تاني'
    ]},
    { v: '1.4.8', d: '30 ديسمبر 2026', items: [
      'كلمة «كاش» بقت «نقدي» في كل التطبيق'
    ]},
    { v: '1.4.7', d: '30 ديسمبر 2026', items: [
      'الأرقام بتتقرا من كلمات السطر نفسه بمكانها، مش بتقطيع صورة — فالرقم مابيتقطعش في النص',
      'البوليصة ١٢ رقم بالظبط',
      'المنطقة مابتدخلش في الاسم',
      'لما تخرج من التطبيق وترجع تلاقيه زي ما سيبته — نفس الشاشة ونفس الأوردر اللي كنت بتكتبه، والتحديث بيكمّل'
    ]},
    { v: "1.4.6", d: '30 ديسمبر 2026', items: [
      'رقم الفون ورقم الفون التاني: ١١ رقم بالظبط ويبدأ بـ٠١ — في القراءة وفي الكتابة، ومش بيحفظ رقم ناقص'
    ]},
    { v: '1.4.5', d: '30 ديسمبر 2026', items: [
      'كل رقم بيتقرا ٦ مرات (٣ تكبيرات × عادي وأبيض وأسود) والقراءة اللي تتفق عليها الأغلبية هي اللي بتتحفظ',
      'القراءة الناقصة اللي ناقصها رقم بتخسر قدام القراءة الكاملة',
      'كرت الأوردر: نقدي و«لم يسلم» فوق على الشمال والمبلغ تحتهم، و«1 لسه متسلّمش» بدل الجمع',
      'شلت خانة «رقم الليدر» من الفورم'
    ]},
    { v: '1.4.4', d: '30 ديسمبر 2026', items: [
      'مفيش خانة رقم بتفضل فاضية: لو القراءة مش متأكد منها بتتحط أحسن قراءة وبتتعلّم بلون تحتها عشان تراجعها، مش تفضل فاضية',
      '«اسم اللي سلّم»: تدوس الخانة يطلعلك اختيارين — المندوب والسواق — ولو عايز تكتب بنفسك براحتك'
    ]},
    { v: '1.4.3', d: '30 ديسمبر 2026', items: [
      'قيمة المستند بتتبني صح: الجزء الصحيح + الفاصلة (نقطة أو فاصلة) + رقمين، فـ5005.05 بتطلع 5005.05'
    ]},
    { v: '1.4.2', d: '30 ديسمبر 2026', items: [
      'كل عمود رقمي (البوليصة، القيمة، العدد، التليفون) بيتقرا لوحده من صورته المكبّرة، مش من قراءة السطر كله',
      'كل رقم بيتأكد من شكله قبل ما يتحفظ: البوليصة ١٢–١٤ رقم، القيمة رقمين عشريين، العدد رقم أو رقمين — ولو مش مطابق يتقرا تاني أكبر، ولو فشل الخانة تفضل فاضية بدل رقم غلط'
    ]},
    { v: '1.4.1', d: '30 ديسمبر 2026', items: [
      'الأرقام بتتقرا من عمودها هي بمحرك الأرقام، فقيمة المستند مابتنقصش رقم',
      'الصورة بتتكبر أكتر قبل القراءة عشان الأرقام الصغيرة تتقري صح',
      'التليفون التاني بيتقرا من الخانة اللي فيها رقمين وبيتملا لوحده',
      'شلت خانة «ملاحظات البوليصة» من شاشة القراءة ومن الفورم',
      'زرار التحديث بقى «جاري تنزيل التحديث» بس، والنسبة تحت الشريط'
    ]},
    { v: '1.4.0', d: '30 ديسمبر 2026', items: [
      'عدد الكراتين بقى رقم واحد من خانته: لو الأرقام اتلزقت مع بعض بناخد أول رقم، ولو قراءة العمود طلعت رقم بنستخدمه هو',
      'اسم الخانة «عدد الكراتين» زي الورقة'
    ]},
    { v: '1.3.9', d: '30 ديسمبر 2026', items: [
      'شكل التنزيل اتظبط: تحت الشريط النسبة بس، وجوه الزرار «جاري تنزيل التحديث» والنسبة تحتها'
    ]},
    { v: '1.3.8', d: '30 ديسمبر 2026', items: [
      'القراءة بقت بترتيب الورقة نفسه: البوليصة، القيمة، العدد، الاسم، المنطقة، العنوان، التليفونين، والملاحظات — كل واحد بياخد دوره من النص المقروء، مش تقطيع بالبكسل',
      'البوليصة بترجع كاملة، والعدد بيطلع صح، والاسم مابياخدش حتة من العنوان، والملاحظات مابتدخلش فيها حتة من العنوان',
      'رقم الليدر بيتقرا لوحده ومابيتحسبش تليفون',
      'سياسة الخصوصية بقت مدخل واحد جوه التطبيق، واللينك العام جواها'
    ]},
    { v: '1.3.7', d: '30 ديسمبر 2026', items: [
      'تصدير الأوردرات لملف CSV يفتح في Excel — تبعته للمدير أو تحتفظ بيه',
      'قفل التطبيق برقم سري، وفتح بالبصمة لو الفون فيه بصمة',
      'نسخة احتياطية تلقائية كل أسبوع في مجلد التنزيلات',
      'شاشة تعريف من ٣ خطوات أول مرة تفتح التطبيق',
      'لينك سياسة الخصوصية على النت من جوه الإعدادات'
    ]},
    { v: '1.3.6', d: '30 ديسمبر 2026', items: [
      'زر «أوردر» رجع يفتح شاشة الأوردر — كان بيقف لأن خانة رقم الفون التاني مكانتش موجودة في الفورم',
      'خانة «رقم الفون التاني» بقت في شاشة الأوردر كمان، مش في شاشة القراءة بس'
    ]},
    { v: '1.3.5', d: '30 ديسمبر 2026', items: [
      'حدود الأعمدة بقت بتتظبط على عرض السطر نفسه: لما تقص سطر واحد من غير عناوين، التطبيق بياخد حدود الورقة من أول حبر (البوليصة) لآخر حبر — فالبوليصة وعدد الكراتين بقوا بيتقراوا',
      'الاسم والعنوان والملاحظات كل واحد في خنته، مش نص واحد متقسم',
      'خانة تانية للتليفون: الرقم التاني بيتكتب لوحده',
      'شلت خانة رقم الشحنة',
      'التحديث بيتثبت من جوه التطبيق: «تحقق من التحديثات» بينزّل الملف ويفتح شاشة التثبيت بنفسه'
    ]},
    { v: '1.3.4', d: '30 ديسمبر 2026', items: [
      'موزّع الخانات اتعاد بناؤه من الأول: بقى دالة لوحدها بتاخد نص القراءة وتطلع كل خانة في مكانها — ومعه اختبار على نص ورقك الحقيقي (17 فحص، كلهم ناجحين)',
      'كل خانة ليها قيمة في الورقة بقت تطلع مليانة: بوليصة الشحن، قيمة المستند، عدد الكراتين، الاسم، المنطقة، العنوان، التليفون، وملاحظات البوليصة',
      'التليفون بيطلع بالرقمين اللي في الخلية',
      'الترتيب بقى زي الورقة من اليمين للشمال: بوليصة الشحن، قيمة المستند، عدد الكراتين، الاسم، المنطقة، العنوان، ملاحظات البوليصة، رقم التليفون، ورقم الشحنة',
      'مربع القص بقى بيفتح على سطر واحد من الورقة (مش الورقة كلها) — تصوير وسحب وخلاص، و«الكل» لو عايز الورقة كلها'
    ]},
    { v: '1.3.3', d: '30 ديسمبر 2026', items: [
      'القراءة بقت على شكل الورقة نفسها: التطبيق بيلاقي صف عناوين الأعمدة ويظبط عرض الورقة على مكان العناوين، ويقص كل عمود عند حدّه — فالعنوان الطويل مش بينزل في خانة المنطقة تاني',
      'خانة التليفون بقت بتاخد الرقمين اللي مكتوبين في الخلية (مش رقم واحد)',
      '«اسم اللي سلّم» بقى لكل أوردر لوحده: تقدر تكتبه أو تختار بضغطة من الأسماء اللي على الورقة (المندوب أو السواق اللي استلم الشحنة)',
      'ملخص الورقة في شاشة القراءة: رقم الشحنة، التاريخ، إجمالي الصافي، وإجمالي البوالص',
      'اسم المستلم اللي فوق الورقة = السواق اللي استلم الشحنة، مش العميل — مش بيتحط في خانة الاسم؛ العميل هو اللي في عمود «الإسم» جوه الجدول',
      'خانة المنطقة بتتخطى كلمة «المنطقة» المطبوعة في كل سطر، مش بتاخدها كاسم منطقة'
    ]},
    { v: '1.3.2', d: '30 ديسمبر 2026', items: [
      'مربع القص: المقابض الكبيرة اتشالت وبقيت زوايا رفيعة، والمربع بيصغر لأي حجم — مش واقف عند حد',
      'بصباعين تقدر تزوّم الصورة وتحركها، فتقدر توصل لسطر واحد بالظبط وتشوفه كبير',
      '«اسم المستلم» بقى «الاسم» وبيقرى من خانة الاسم في الورقة',
      '«عدد» بقى «عدد الكراتين»، وضفنا خانة «اسم اللي سلّم»',
      'القراءة بقت أسرع وأدق: التطبيق بيلاقي خطوط الجدول نفسها في الصورة ويقص على الأعمدة دي (مش على مكان عنوان العمود)، وبيقرا كل خانة لوحدها بأرقام إنجليزي بس — فالرقم مش هيتلخبط مع عمود جنبه، والحرف الزايد اللي كان بيتلزق في رقم البوليصة اتشال',
      'لو الصورة فيها كذا سطر، التطبيق بيقرا أول سطر ويقولك كام سطر في الورقة — وأدق حاجة إنك تقص على سطر واحد'
    ]},
    { v: '1.3.1', d: '30 ديسمبر 2026', items: [
      'مربع قص الصورة بقى بإيدك بالكامل: اسحب الضلع اليمين أو الشمال أو اللي فوق أو اللي تحت، أو أي ركن، أو اسحب من النص عشان تنقل المربع. وفي زرار «الكل» لو عايز الصورة كلها',
      '«رقم البوليصة» بقى «بوليصة الشحن» زي الورقة، و«المبلغ» بقى «قيمة المستند»',
      'خانات جديدة زي الورقة بالحرف: رقم الشحنة، عدد، المنطقة، العنوان، اسم المستلم، رقم الليدر، ملاحظات البوليصة — تحت «تفاصيل البوليصة»',
      'القراءة بقت خانة خانة: التطبيق بيلاقي عنوان الأعمدة في الورقة ويقص الصورة على الأعمدة دي، وكل خانة بتتقرا لوحدها باللغة اللي تنفعها (أرقام إنجليزي، أسماء عربي) — فمفيش أرقام بتتداخل تاني',
      'شاشة القراءة بقت بتوريك كل خانة في مكانها، وبتقولك أنهي خانات مقدرش يقراها بدل ما تحط قيمة غلط'
    ]},
    { v: '1.3.0', d: '29 ديسمبر 2026', items: [
      'اللوجو بقى الصندوق الأيزومترك: أيقونة التطبيق بكل المقاسات (وعلى الشاشة الرئيسية)، والأيقونة التكيفية، وشاشة البداية، وعلامة الهيدر',
      'شاشة البداية: السطر الأخير «Made by Ismail Ahmed» إنجليزي بالكامل'
    ]},
    { v: '1.2.11', d: '29 ديسمبر 2026', items: [
      'شاشة البداية: السطر الأخير بقى إنجليزي بالكامل — «Made by Ismail Ahmed» من غير «م/» ومن غير عربي في السطر ده'
    ]},
    { v: '1.2.10', d: '29 ديسمبر 2026', items: [
      'زرار «تواصل معايا على واتساب» بيفتح واتساب برسالة جاهزة: «السلام عليكم ورحمة الله وبركاته» — في «حول» وفي سياسة الخصوصية وفي حقوق الملكية',
      'نص زرار الواتساب بقى في نص الزرار بالظبط، والنص الطويل بيلف في النص مش بيروح على جنب',
      'زرار «اقترح فكرة أو ميزة» زي ما هو برسالته الجاهزة',
      'في «حول»: خط رفيع فاصل بين الاسم وتعريف التطبيق'
    ]},
    { v: '1.2.9', d: '29 ديسمبر 2026', items: [
      'أيقونة التطبيق الجديدة: M مونوجرام على خلفية خضرا متدرجة — الأيقونة على الشاشة الرئيسية، والأيقونة التكيفية، وشاشة البداية',
      'أسهم التاريخ في الهيدر بقت لبرّه: الشمال بيشاور شمال واليمين بيشاور يمين',
      'شيلنا كلمة «المندوب» من تحت الاسم في «حول» — «م/ إسماعيل أحمد» وبس',
      'الإعدادات اتظبطت: العمولة والنسخة الاحتياطية بقوا أصغر وأوضح، وكل قسم في مكانه بمسافات متساوية'
    ]},
    { v: '1.2.8', d: '29 ديسمبر 2026', items: [
      'الهيدر اتظبط: «المندوب» على اليمين، والتاريخ بين سهمي التنقل في النص، وزرار الوضع الداكن/الفاتح على الشمال في مكانه',
      'الدفع المقسّم: الأوردر ينفع يبقى جزء نقدي وجزء على ماكينة فوري — تحط المبلغين والمجموع لازم يساوي قيمة الأوردر، والحسابات والإحصائيات بتحسب الجزئين',
      'القايمة بتبيّن إن الأوردر مقسّم (نقدي + فوري) وتحت كل أوردر الجزئين بالتفصيل',
      'سياسة الخصوصية: في آخر الصفحة جزء «لو عندك سؤال» وزر واتساب للدعم',
      'الاسم في التطبيق كله بقى «م/ إسماعيل أحمد» (عن التطبيق، حقوق الملكية والترخيص، الدعم)'
    ]},
    { v: '1.2.7', d: '29 ديسمبر 2026', items: [
      'إصلاح شاشة البداية: كلمة «مرحبا» كانت بتطلع شريط بنفسجي ممتلئ والكلام مش باين — بقت نص عادي بلون واضح (أبيض في الداكن، أخضر في الفاتح)',
      'التاريخ بقى بين سهمي التنقل في أعلى الشاشة، وشيلنا التكرار من الهيدر — ودوس على التاريخ ترجع للنهاردة'
    ]},
    { v: '1.2.6', d: '29 ديسمبر 2026', items: [
      'زرار في أعلى كل شاشة بيقلب بين الوضع الداكن والوضع الفاتح',
      'الاختيار بيتحفظ ويفضل زي ما هو في كل الشاشات والصفحات والشيتات',
      'أول تشغيل بيمشي على وضع الفون نفسه، وبعد كده اختيارك هو اللي يمشي'
    ]},
    { v: '1.2.5', d: '29 ديسمبر 2026', items: [
      'مربع تحديث على الشاشة الرئيسية: رقم الإصدار الجديد وقائمة الإضافات وزرار «تحديث» وزرار «إلغاء» — بيظهر لوحده أول ما يفتح التطبيق لو فيه نسخة أحدث',
      'زرار التنزيل بيسحب ملف النسخة من GitHub Releases لوحده جوه التطبيق، بشريط تقدّم وبعدها تثبيت',
      'إصلاح: سطر «فيه نسخة جديدة» بقى تحته زرار تنزيل حقيقي'
    ]},
    { v: '1.2.4', d: '28 ديسمبر 2026', items: [
      'لمسة جمالية على كل الشاشات: زر أساسي واحد ممتلئ في كل شاشة والباقي بحدود رقيقة',
      'أزرار بنفس الارتفاع في الصف الواحد، وحواف مدورة متسقة، وظل خفيف بدل الحدود التقيلة',
      'حالة ضغط واضحة لكل زر، وحالة تعطيل باهتة',
      'مسافات أريح بين الكروت والصفوف، وشاشة أهدى'
    ]},
    { v: '1.2.3', d: '28 ديسمبر 2026', items: [
      'صفحة «حقوق الملكية والترخيص»: مربع الحقوق، وقسم الاستخدام، وقسم المصادر الخارجية بتراخيصها (Tesseract وtessdata وTesseract4Android وLeptonica وAndroidX)',
      'سياسة الخصوصية بنفس شكل التطبيق التاني: «آخر تحديث» والإصدار، مربع الخلاصة، وأقسام واضحة، وزرار «رجوع للتطبيق»',
      'ترتيب الإعدادات اتطابق أكتر مع التطبيق التاني: «حول» فوق سطر الإصدار، والترخيص جوه كارت «حول»'
    ]},
    { v: '1.2.2', d: '28 ديسمبر 2026', items: [
      'شاشة الإعدادات بقت بنفس ترتيب وتنسيق التطبيق التاني: أقسام واضحة، وكارت «حول» فيه الاسم ووصف التطبيق وزر واتساب وسياسة الخصوصية',
      'صفحة جديدة «مصادر البيانات والترخيص»: محرك Tesseract وموديلات اللغة والمكتبات وتراخيصها',
      'زر «اقترح فكرة أو ميزة» بيفتح واتساب برسالة جاهزة',
      'سطر الحقوق والإصدار تحت كارت «حول»'
    ]},
    { v: '1.2.1', d: '28 ديسمبر 2026', items: [
      'إصلاح: التطبيق كان ممكن يقف على شاشة البداية ومش يفتح — دلوقتي الشاشة بتفتح دايمًا، وأي غلط في الواجهة بيتلقط بدل ما يعلّق التطبيق',
      'التحقق من التحديثات بقى في الخلفية بعد ما الواجهة تظهر، ولو مفيش نت بيسكت',
      'محرك القراءة بيتحمّل أول مرة تضغط «اقرأ الأرقام من الصورة» بس'
    ]},
    { v: '1.2.0', d: '28 ديسمبر 2026', items: [
      '«اقرأ الأرقام من الصورة»: بعد ما تقصّ سطر العميل، التطبيق يقرا رقم البوليصة واسم العميل ورقم الفون والمبلغ ويعرضهم في شاشة مراجعة قبل الحفظ — كله على الفون ومن غير إنترنت',
      'خانة جديدة لرقم الفون في الأوردر',
      'المصروف الواحد يقدر ياخد أكتر من نوع (بنزين + مواصلات مثلًا)',
      'شاشة بداية فيها لوجو وكلمة «مرحبا»',
      'زر «تحقق من التحديثات» بينزّل النسخة الجديدة ويثبتها من جوه التطبيق، ولو فيه تحديث بيظهر على الشاشة الرئيسية',
      'قسم «حول» وقسم «سياسة الخصوصية» في الإعدادات'
    ]}
  ];
  var MONTHS = ['يناير','فبراير','مارس','أبريل','مايو','يونيو','يوليو','أغسطس','سبتمبر','أكتوبر','نوفمبر','ديسمبر'];
  var DAYS = ['الأحد','الاثنين','الثلاثاء','الأربعاء','الخميس','الجمعة','السبت'];
  var DAYS_SHORT = ['حد','اتنين','تلات','أربع','خميس','جمعة','سبت'];

  var S = { rate: 4, orders: [], expenses: [] };
  var view = 'home';
  var dayKey = todayKey();
  var monthDate = startOfMonth(new Date());
  var orderDraft = null;
  var expDraft = null;
  var confirmCb = null;

  /* ---------------- helpers ---------------- */
  function $(id) { return document.getElementById(id); }
  /* Attach a listener only if the element is on the page: one missing id must
     never be able to stop the app from opening. */
  function on(id, ev, fn) {
    var el = $(id);
    if (el) el.addEventListener(ev, fn);
  }
  /* ---------------- الوضع الداكن / الفاتح ---------------- */
  var THEME_KEY = 'mandoub.theme';

  function systemTheme() {
    try {
      if (NATIVE && typeof NATIVE.systemTheme === 'function') {
        var t = NATIVE.systemTheme();
        if (t === 'dark' || t === 'light') return t;
      }
    } catch (e) {}
    try {
      if (window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches) return 'dark';
    } catch (e) {}
    return 'light';
  }

  function storedTheme() {
    try {
      var v = localStorage.getItem(THEME_KEY);
      return (v === 'dark' || v === 'light') ? v : null;
    } catch (e) { return null; }
  }

  function currentTheme() {
    return document.documentElement.getAttribute('data-theme') === 'dark' ? 'dark' : 'light';
  }

  function applyTheme(mode, save) {
    var dark = mode === 'dark';
    document.documentElement.setAttribute('data-theme', dark ? 'dark' : 'light');
    var meta = document.getElementById('theme-color');
    if (meta) meta.setAttribute('content', dark ? '#0E1519' : '#0B5D46');
    if (save) { try { localStorage.setItem(THEME_KEY, dark ? 'dark' : 'light'); } catch (e) {} }
    try { if (NATIVE && typeof NATIVE.setTheme === 'function') NATIVE.setTheme(dark ? 'dark' : 'light'); } catch (e) {}
    var label = dark ? 'الوضع الفاتح' : 'الوضع الداكن';
    var all = document.querySelectorAll('[data-theme-toggle]');
    for (var i = 0; i < all.length; i++) {
      all[i].setAttribute('aria-label', label);
      all[i].setAttribute('title', label);
    }
  }

  function toggleTheme() {
    applyTheme(currentTheme() === 'dark' ? 'light' : 'dark', true);
    toast(currentTheme() === 'dark' ? 'الوضع الداكن' : 'الوضع الفاتح');
  }

  function pad(n) { return (n < 10 ? '0' : '') + n; }
  function todayKey() { var d = new Date(); return keyOf(d); }
  function keyOf(d) { return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()); }
  function parseKey(k) { var p = String(k).split('-'); return new Date(+p[0], +p[1] - 1, +p[2]); }
  function startOfMonth(d) { return new Date(d.getFullYear(), d.getMonth(), 1); }
  function addDays(k, n) { var d = parseKey(k); d.setDate(d.getDate() + n); return keyOf(d); }
  function uid() { return Date.now().toString(36) + Math.random().toString(36).slice(2, 7); }
  function num(v, d) { v = Number(v); return isFinite(v) ? v : d; }
  function round2(n) { return Math.round(n * 100) / 100; }

  function fmt(n) {
    n = round2(num(n, 0));
    var neg = n < 0; n = Math.abs(n);
    var s = n.toLocaleString('en-US', { maximumFractionDigits: 2 });
    return (neg ? '-' : '') + s;
  }
  function money(n) { return fmt(n) + ' ج.م'; }

  /* ---------------- photos ----------------
     A photo is one JPEG in the app's private files folder. The order only
     keeps its file name, so the text backup code carries the name and not the
     picture: restore it on the same phone and the photo is still there, on
     another phone the order just shows no photo.
  */
  var NATIVE = window.MandoubNative || null;
  function nativeOk() { return !!(NATIVE && typeof NATIVE.pick === 'function'); }
  var photoBase = (function () {
    if (!nativeOk()) return 'photos/';   // the screenshot harness only
    try { if (location.protocol === 'file:') return NATIVE.photoDirUrl(); } catch (e) {}
    return location.origin + '/photos/';
  })();
  var photoNames = null;      // names of the photo files that are on this phone
  function refreshPhotoNames() {
    photoNames = null;
    if (!nativeOk()) return;
    try {
      var arr = JSON.parse(NATIVE.listPhotos() || '[]');
      photoNames = {};
      arr.forEach(function (n) { photoNames[n] = 1; });
    } catch (e) { photoNames = null; }
  }
  function photoName(v) {
    var n = String(v || '');
    return /^[a-z0-9.\-]{1,60}\.jpg$/.test(n) ? n : '';
  }
  function photoExists(name) {
    if (!name) return false;
    if (!nativeOk()) return true;      // harness: trust the seed
    if (!photoNames) return true;      // unknown: let the <img> try
    return !!photoNames[name];
  }
  function photoUrl(name) { return photoBase + name; }
  var photoToken = 0, photoBusy = false, photoTimer = null, photoRemoved = [];

  function closeOrderSheet() {
    // a photo added and then abandoned (sheet closed without saving) is not
    // worth keeping: nothing points at it any more.
    if (draft && draft.photo) {
      var used = {};
      S.orders.forEach(function (o) { if (o.photo) used[o.photo] = 1; });
      if (!used[draft.photo]) { rememberRemoved(draft.photo); cleanupPhotos(); }
    }
    closeSheet('order-sheet');
  }
  function rememberRemoved(name) {
    if (name && photoRemoved.indexOf(name) < 0) photoRemoved.push(name);
  }
  function cleanupPhotos() {
    if (!photoRemoved.length) return;
    var used = {};
    S.orders.forEach(function (o) { if (o.photo) used[o.photo] = 1; });
    if (nativeOk()) {
      photoRemoved.forEach(function (n) {
        if (used[n]) return;
        try { NATIVE.deletePhoto(n); } catch (e) {}
      });
    }
    photoRemoved = [];
    refreshPhotoNames();
  }

  /* ---------------- storage ---------------- */
  function load() {
    var raw = null;
    try { raw = localStorage.getItem(STORE); } catch (e) {}
    var data = null;
    if (raw) { try { data = JSON.parse(raw); } catch (e) { data = null; } }
    if (data && typeof data === 'object') {
      S.rate = num(data.rate, 4);
      S.orders = Array.isArray(data.orders) ? data.orders.map(cleanOrder).filter(Boolean) : [];
      S.expenses = Array.isArray(data.expenses) ? data.expenses.map(cleanExpense).filter(Boolean) : [];
    }
  }
  function save() {
    try {
      localStorage.setItem(STORE, JSON.stringify({ rate: S.rate, orders: S.orders, expenses: S.expenses }));
    } catch (e) {}
  }
  function cleanOrder(o) {
    if (!o || typeof o !== 'object') return null;
    return {
      id: String(o.id || uid()),
      date: /^\d{4}-\d{2}-\d{2}$/.test(o.date) ? o.date : todayKey(),
      waybill: String(o.waybill || '').slice(0, 40),
      qty: String(o.qty || '').slice(0, 10),
      area: String(o.area || '').slice(0, 60),
      address: String(o.address || '').slice(0, 160),
      deliveredBy: String(o.deliveredBy || '').slice(0, 80),
      leader: String(o.leader || '').slice(0, 20),
      bnotes: String(o.bnotes || '').slice(0, 160),
      phone: String(o.phone || '').slice(0, 20),
      phone2: String(o.phone2 || '').slice(0, 20),
      customer: String(o.customer || '').slice(0, 80),
      amount: Math.max(0, num(o.amount, 0)),
      pay: (o.pay === 'fawry' || o.pay === 'split') ? o.pay : 'cash',
      cash: 0,
      fawry: 0,
      delivered: o.delivered !== false,
      note: String(o.note || '').slice(0, 200),
      photo: photoName(o.photo),
      cash: splitParts(o).cash,
      fawry: splitParts(o).fawry,
      ts: num(o.ts, Date.now())
    };
  }

  /* عميل بيدفع جزء نقدي وجزء على ماكينة فوري: الاتنين لازم يساووا قيمة
     الأوردر. الأوردرات القديمة (نقدي أو فوري بالكامل) بتتظبط لوحدها هنا. */
  function splitParts(o) {
    var amount = Math.max(0, num(o.amount, 0));
    if (o.pay === 'fawry') return { cash: 0, fawry: amount };
    if (o.pay !== 'split') return { cash: amount, fawry: 0 };
    var cash = Math.max(0, Math.min(amount, num(o.cash, 0)));
    return { cash: round2(cash), fawry: round2(amount - cash) };
  }

  function cleanExpense(x) {
    if (!x || typeof x !== 'object') return null;
    return {
      id: String(x.id || uid()),
      date: /^\d{4}-\d{2}-\d{2}$/.test(x.date) ? x.date : todayKey(),
      amount: Math.max(0, num(x.amount, 0)),
      cat: String(x.cat || 'أخرى').slice(0, 60),
      note: String(x.note || '').slice(0, 200),
      ts: num(x.ts, Date.now())
    };
  }

  /* ---------------- maths ---------------- */
  function dayStats(key) {
    var os = S.orders.filter(function (o) { return o.date === key; });
    var collected = 0, cash = 0, fawry = 0, delivered = 0;
    os.forEach(function (o) {
      if (o.delivered) {
        collected += o.amount; delivered++;
        cash += num(o.cash, o.pay === 'fawry' ? 0 : o.amount);
        fawry += num(o.fawry, o.pay === 'fawry' ? o.amount : 0);
      }
    });
    var exp = S.expenses.filter(function (x) { return x.date === key; })
      .reduce(function (a, x) { return a + x.amount; }, 0);
    var comm = round2(collected * S.rate / 1000);
    return {
      orders: os, count: os.length, delivered: delivered,
      collected: round2(collected), cash: round2(cash), fawry: round2(fawry),
      exp: round2(exp), comm: comm, net: round2(comm - exp)
    };
  }
  function monthStats(y, m) {
    var prefix = y + '-' + pad(m + 1);
    var collected = 0, comm = 0, exp = 0, count = 0, days = 0;
    var seen = {};
    S.orders.forEach(function (o) {
      if (o.date.indexOf(prefix) !== 0) return;
      count++;
      seen[o.date] = 1;
      if (o.delivered) collected += o.amount;
    });
    S.expenses.forEach(function (x) {
      if (x.date.indexOf(prefix) !== 0) return;
      exp += x.amount; seen[x.date] = 1;
    });
    comm = round2(collected * S.rate / 1000);
    return {
      collected: round2(collected), comm: comm, exp: round2(exp),
      net: round2(comm - exp), count: count, days: Object.keys(seen).length
    };
  }

  /* ---------------- date labels ---------------- */
  function dateLabel(key) {
    var d = parseKey(key);
    var today = todayKey();
    if (key === today) return 'النهاردة · ' + DAYS[d.getDay()] + ' ' + d.getDate() + ' ' + MONTHS[d.getMonth()];
    var y = parseKey(today); y.setDate(y.getDate() - 1);
    if (key === keyOf(y)) return 'امبارح · ' + DAYS[d.getDay()] + ' ' + d.getDate() + ' ' + MONTHS[d.getMonth()];
    var s = DAYS[d.getDay()] + ' ' + d.getDate() + ' ' + MONTHS[d.getMonth()];
    if (d.getFullYear() !== new Date().getFullYear()) s += ' ' + d.getFullYear();
    return s;
  }
  function shortDate(key) {
    var d = parseKey(key);
    return d.getDate() + ' ' + MONTHS[d.getMonth()];
  }

  /* ---------------- render: home ---------------- */
  function renderHome() {
    var st = dayStats(dayKey);
    /* التاريخ بين السهمين: «النهاردة · » و«امبارح · » مالهومش لازمة هناك،
       والشيب الصغير هو اللي بيقول إنك مش على النهاردة */
    $('home-date').textContent = dateLabel(dayKey)
      .replace(/^(النهاردة|امبارح) · /, '');
    $('h-collected').textContent = fmt(st.collected);
    $('h-cash').textContent = fmt(st.cash);
    $('h-fawry').textContent = fmt(st.fawry);
    $('h-count').textContent = String(st.count);
    $('h-comm').textContent = fmt(st.comm);
    $('h-exp').textContent = fmt(st.exp);
    $('h-net').textContent = fmt(st.net);
    $('h-net').classList.toggle('red', st.net < 0);

    var pending = st.count - st.delivered;
    $('h-pending').textContent = pending > 0
      ? (pending === 1 ? '1 لسه متسلّمش' : (pending + ' لسه متسلّموش'))
      : (st.count ? 'كله اتسلّم' : '');
    var isToday = (dayKey === todayKey());
    $('home-date').classList.toggle('off', !isToday);
    $('home-date').setAttribute('aria-label', isToday ? 'التاريخ' : 'ارجع للنهاردة');
    $('next-day').disabled = (dayKey >= todayKey());

    var list = $('order-list');
    if (!st.orders.length) {
      list.innerHTML =
        '<div class="empty"><b>مفيش أوردرات ' + (dayKey === todayKey() ? 'النهاردة' : 'في اليوم ده') + '</b>' +
        '<small>اضغط «+ أوردر» تحت وسجّل أول أوردر في ثواني.</small></div>';
      return;
    }
    var sorted = st.orders.slice().sort(function (a, b) { return b.ts - a.ts; });
    list.innerHTML = sorted.map(function (o) {
      var payBadge = o.pay === 'split'
        ? '<span class="badge split">نقدي + فوري</span>'
        : (o.pay === 'fawry'
          ? '<span class="badge fawry">فوري</span>'
          : '<span class="badge cash">نقدي</span>');
      var splitLine = o.pay === 'split'
        ? '<div class="row-note">نقدي ' + fmt(o.cash) + ' · فوري ' + fmt(o.fawry) + '</div>'
        : '';
      var stateBadge = o.delivered ? '' : '<span class="badge no">لم يسلم</span>';
      var wb = o.waybill ? '#' + esc(o.waybill) : 'بدون رقم';
      var cust = o.customer ? esc(o.customer) : 'عميل بدون اسم';
      if (o.phone) cust += ' <span class="row-phone">' + esc(o.phone) + '</span>';
      var note = o.note ? '<div class="row-note">✎ ' + esc(o.note) + '</div>' : '';
      var thumb = (o.photo && photoExists(o.photo))
        ? '<span class="row-thumb"><img src="' + esc(photoUrl(o.photo)) + '" alt="" onerror="this.parentNode.remove()"></span>'
        : '';
      return '<button class="row" data-order="' + o.id + '">' + thumb +
        '<div class="row-main">' +
          '<div class="row-top"><span class="wb">' + wb + '</span></div>' +
          '<div class="row-sub">' + cust + '</div>' + splitLine + note +
        '</div>' +
        '<div class="row-side">' +
          '<div class="row-badges">' + payBadge + stateBadge + '</div>' +
          '<div class="row-amount"><b>' + fmt(o.amount) + ' <small style="font-size:11.5px;font-weight:600;color:#75858F">ج.م</small></b></div>' +
        '</div>' +
      '</button>';
    }).join('');
  }

  /* ---------------- render: month ---------------- */
  function renderMonth() {
    var y = monthDate.getFullYear(), m = monthDate.getMonth();
    var ms = monthStats(y, m);
    $('month-name').textContent = MONTHS[m] + ' ' + y;
    $('m-collected').textContent = fmt(ms.collected);
    $('m-comm').textContent = fmt(ms.comm);
    $('m-exp').textContent = fmt(ms.exp);
    $('m-net').textContent = fmt(ms.net);
    $('m-net').classList.toggle('neg', ms.net < 0);
    $('m-days').textContent = ms.days ? (ms.days + ' يوم فيه حركة') : '';
    $('next-month').disabled = (y > new Date().getFullYear()) ||
      (y === new Date().getFullYear() && m >= new Date().getMonth());

    var prefix = y + '-' + pad(m + 1);
    var keys = {};
    S.orders.forEach(function (o) { if (o.date.indexOf(prefix) === 0) keys[o.date] = 1; });
    S.expenses.forEach(function (x) { if (x.date.indexOf(prefix) === 0) keys[x.date] = 1; });
    var list = Object.keys(keys).sort().reverse();
    var box = $('month-list');
    if (!list.length) {
      box.innerHTML = '<div class="empty"><b>مفيش حركة في الشهر ده</b><small>كل يوم تسجّل فيه أوردر أو مصروف هيظهر هنا بإجماليه.</small></div>';
      return;
    }
    box.innerHTML = list.map(function (k) {
      var st = dayStats(k), d = parseKey(k);
      var parts = [];
      parts.push(st.count ? (st.count + ' أوردر') : 'مصاريف بس');
      if (st.collected) parts.push('تحصيل ' + fmt(st.collected));
      if (st.exp) parts.push('مصاريف ' + fmt(st.exp));
      return '<button class="row day-row" data-day="' + k + '">' +
        '<div class="day-badge">' + d.getDate() + '<small>' + DAYS_SHORT[d.getDay()] + '</small></div>' +
        '<div class="row-main">' +
          '<div class="row-sub" style="font-size:13px;color:#3C4B57;font-weight:600">' + parts.join(' · ') + '</div>' +
        '</div>' +
        '<div class="row-amount"><span class="muted" style="font-size:10.5px;font-weight:700">صافي</span>' +
          '<b' + (st.net < 0 ? ' style="color:#CE4356"' : '') + '>' + fmt(st.net) + '</b></div>' +
      '</button>';
    }).join('');
  }

  /* ---------------- render: expenses ---------------- */
  function renderExpenses() {
    var st = dayStats(todayKey());
    $('x-today').textContent = money(st.exp);
    $('exp-sub').textContent = 'إجمالي الشهر ' + money(monthStats(new Date().getFullYear(), new Date().getMonth()).exp);
    var list = S.expenses.slice().sort(function (a, b) {
      return a.date === b.date ? b.ts - a.ts : (a.date < b.date ? 1 : -1);
    });
    var box = $('expense-list');
    if (!list.length) {
      box.innerHTML = '<div class="empty"><b>مفيش مصاريف مسجّلة</b><small>سجّل البنزين والأكل وأي مصروف، وبيتخصم من صافي اليوم.</small></div>';
      return;
    }
    box.innerHTML = list.slice(0, 200).map(function (x) {
      return '<button class="row" data-expense="' + x.id + '">' +
        '<div class="row-main">' +
          '<div class="row-top"><span class="cat-chip">' + esc(x.cat) + '</span>' +
            '<span class="muted" style="font-size:12px">' + shortDate(x.date) + '</span></div>' +
          '<div class="row-sub">' + (x.note ? esc(x.note) : 'بدون ملاحظات') + '</div>' +
        '</div>' +
        '<div class="row-amount"><b style="color:#CE4356">' + fmt(x.amount) + ' <small style="font-size:11.5px;font-weight:600">ج.م</small></b></div>' +
      '</button>';
    }).join('');
  }

  /* ---------------- render: settings ---------------- */
  function renderSettings() {
    $('rate-input').value = String(S.rate);
    $('about-version').textContent = VERSION;
    paintLockLines();
    var pv = $('privacy-ver');
    if (pv) pv.textContent = VERSION;
    rateHint();
  }
  function rateHint(msg, kind) {
    var h = $('rate-hint');
    if (msg) { h.textContent = msg; h.className = 'hint ' + (kind || ''); return; }
    var pct = round2(S.rate / 10);
    h.textContent = 'يعني ' + pct + '% من كل تحصيل. مثال: 10,000 ج.م تحصيل = ' + fmt(10000 * S.rate / 1000) + ' ج.م عمولة.';
    h.className = 'hint';
  }


  /* ---------------- app lock ---------------- */
  var LK = (function () {
    try { return JSON.parse(localStorage.getItem('mandoub.lock') || '{}') || {}; } catch (e) { return {}; }
  })();
  var unlocked = false, lockMode = 'unlock';

  function saveLock() {
    try { localStorage.setItem('mandoub.lock', JSON.stringify(LK)); } catch (e) {}
  }
  function pinHash(p) {
    var h = 2166136261, str = 'mandoub|' + p;
    for (var i = 0; i < str.length; i++) {
      h ^= str.charCodeAt(i);
      h = (h * 16777619) >>> 0;
    }
    return ('0000000' + h.toString(16)).slice(-8);
  }
  function hasFp() {
    try { return !!(NATIVE && NATIVE.hasFingerprint && NATIVE.hasFingerprint()); } catch (e) { return false; }
  }
  function paintLockLines() {
    var b = $('lock-open');
    if (b) b.textContent = LK.on ? 'مقفول — إلغاء' : 'إعداد';
    var l = $('auto-backup-line');
    if (l) {
      var last = Number(localStorage.getItem('mandoub.lastBackup') || 0);
      l.textContent = last ? dayText(new Date(last)) : 'لسه ماعملتش';
    }
  }
  function dayText(d) {
    try {
      return d.getDate() + ' ' + ['يناير', 'فبراير', 'مارس', 'أبريل', 'مايو', 'يونيو', 'يوليو',
        'أغسطس', 'سبتمبر', 'أكتوبر', 'نوفمبر', 'ديسمبر'][d.getMonth()];
    } catch (e) { return '—'; }
  }
  function showLock(mode) {
    lockMode = mode;
    var box = $('lock-screen');
    if (!box) return;
    $('lock-input').value = '';
    $('lock-hint').textContent = mode === 'set'
      ? 'اكتب رقم سري من ٤ أرقام على الأقل' : 'اكتب الرقم السري';
    $('lock-go').textContent = mode === 'set' ? 'احفظ الرقم' : 'افتح';
    $('lock-fp').hidden = mode === 'set' || !hasFp();
    $('lock-forgot').hidden = mode === 'set';
    box.hidden = false;
    document.body.style.overflow = 'hidden';
    setTimeout(function () { try { $('lock-input').focus(); } catch (e) {} }, 200);
  }
  function hideLock() {
    $('lock-screen').hidden = true;
    document.body.style.overflow = '';
  }
  function unlockOk() {
    unlocked = true;
    hideLock();
  }
  function lockGo() {
    var pin = String($('lock-input').value || '').replace(/[^0-9]/g, '');
    if (lockMode === 'set') {
      if (pin.length < 4) { $('lock-hint').textContent = 'الرقم لازم ٤ أرقام على الأقل'; return; }
      LK.on = true;
      LK.hash = pinHash(pin);
      saveLock();
      unlocked = true;
      hideLock();
      paintLockLines();
      toast('القفل اتفعّل');
      return;
    }
    if (pinHash(pin) === LK.hash) { unlockOk(); return; }
    $('lock-hint').textContent = 'الرقم غلط — جرّب تاني';
    $('lock-input').value = '';
  }
  function lockFingerprint() {
    if (NATIVE && NATIVE.askFingerprint) NATIVE.askFingerprint();
    else $('lock-hint').textContent = 'البصمة مش متاحة على الجهاز ده';
  }
  function lockForgot() {
    $('lock-hint').textContent = hasFp()
      ? 'افتح بالبصمة، أو استعيد نسخة احتياطية على تثبيت جديد بالكود اللي حفظته.'
      : 'الرقم مش بيتبعت لحد. لو نسيته: ثبّت التطبيق من جديد واستعيد بالكود اللي حفظته.';
  }
  function maybeLock() {
    if (LK.on && !unlocked) showLock('unlock');
  }
  window.MandoubLock = {
    onFingerprint: function (ok) {
      if (ok) { unlockOk(); return; }
      $('lock-hint').textContent = 'البصمة مافتحتش — اكتب الرقم';
    }
  };

  /* ---------------- export + automatic backup ---------------- */
  function csvCell(v) {
    var t = v === null || v === undefined ? '' : String(v);
    if (/[",\n\r]/.test(t)) t = '"' + t.replace(/"/g, '""') + '"';
    return t;
  }
  function ordersCsv() {
    var head = ['التاريخ', 'بوليصة الشحن', 'الاسم', 'الفون', 'الفون التاني', 'المنطقة', 'العنوان',
      'عدد الكراتين', 'قيمة المستند', 'الدفع', 'نقدي', 'فوري', 'ملحوظة', 'اسم اللي سلّم',
      'الليدر', 'ملاحظات البوليصة'];
    var rows = [head.map(csvCell).join(',')];
    S.orders.slice().sort(function (a, b) {
      return String(a.date) < String(b.date) ? -1 : 1;
    }).forEach(function (o) {
      var p = splitParts(o);
      rows.push([o.date, o.waybill, o.customer, o.phone, o.phone2, o.area, o.address,
        o.qty, o.amount,
        o.pay === 'split' ? 'نقدي + فوري' : (o.pay === 'fawry' ? 'فوري' : 'نقدي'),
        p.cash, p.fawry, o.note, o.deliveredBy, o.leader, o.bnotes].map(csvCell).join(','));
    });
    return '\ufeff' + rows.join('\r\n') + '\r\n';
  }
  function exportOrders() {
    var text = ordersCsv();
    var name = 'mandoub-' + todayKey() + '.csv';
    var hint = $('export-hint');
    if (!S.orders.length) { if (hint) hint.textContent = 'مفيش أوردرات تتصدّر'; return; }
    if (NATIVE && NATIVE.saveFile) {
      NATIVE.saveFile(name, text);
      if (hint) hint.textContent = 'اختار التطبيق اللي هتبعت بيه الملف…';
      return;
    }
    try {
      var blob = new Blob([text], { type: 'text/csv;charset=utf-8' });
      var a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = name;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      if (hint) hint.textContent = 'الملف اتنزّل';
    } catch (e) {
      if (hint) hint.textContent = 'مش قادر أعمل الملف';
    }
  }
  function autoBackup(force) {
    var week = 7 * 24 * 60 * 60 * 1000;
    var last = Number(localStorage.getItem('mandoub.lastBackup') || 0);
    if (!force && Date.now() - last < week) return false;
    if (!S.orders.length) return false;
    if (!(NATIVE && NATIVE.saveBackup)) return false;
    NATIVE.saveBackup('mandoub-backup-' + todayKey() + '.csv', ordersCsv());
    return true;
  }
  window.MandoubExport = {
    onResult: function (json) {
      var r = null;
      try { r = typeof json === 'string' ? JSON.parse(json) : json; } catch (e) { r = null; }
      var hint = $('export-hint');
      if (hint) hint.textContent = r && r.ok ? 'الملف جاهز — اختار تبعت بيه فين' : 'مش قادر أكتب الملف';
    },
    onBackup: function (path) {
      var p = String(path || '');
      if (!p) return;
      try { localStorage.setItem('mandoub.lastBackup', String(Date.now())); } catch (e) {}
      paintLockLines();
      toast('نسخة احتياطية اتحفظت');
    }
  };

  /* ---------------- first run intro ---------------- */
  var INTRO = [
    { t: '١. صوّر البوليصة', d: 'اضغط «أوردر» → صورة الأوردر → صوّر سطر الشحنة من الورقة. التطبيق بيقرا الخانات لوحده.' },
    { t: '٢. راجع الخانات', d: 'كل خانة في مكانها زي الورقة: البوليصة، العدد، الاسم، المنطقة، العنوان، الملاحظات، والتليفون. صحّح أي حاجة بصباعك.' },
    { t: '٣. احفظ', d: 'اضغط «حفظ الأوردر» — اليومية والعمولة بتتحسب على طول، والنسخة الاحتياطية بتتحفظ لوحدها كل أسبوع.' }
  ];
  var introStep = 0;
  function paintIntro() {
    var s = INTRO[introStep];
    $('intro-title').textContent = s.t;
    $('intro-text').textContent = s.d;
    $('intro-dots').textContent = 'الخطوة ' + (introStep + 1) + ' من ' + INTRO.length;
    $('intro-next').textContent = introStep === INTRO.length - 1 ? 'يلا بينا' : 'التالي';
  }
  function showIntro() {
    try { if (localStorage.getItem('mandoub.intro') === '1') return; } catch (e) { return; }
    introStep = 0;
    paintIntro();
    $('intro').hidden = false;
  }
  function introNext() {
    if (introStep < INTRO.length - 1) { introStep++; paintIntro(); return; }
    endIntro();
  }
  function endIntro() {
    try { localStorage.setItem('mandoub.intro', '1'); } catch (e) {}
    $('intro').hidden = true;
  }

  /* ---------------- navigation ---------------- */
  var SESSION_KEY = 'mandoub.session';

  // what the open form holds right now, not what was there when it opened:
  // the boxes are the truth until «حفظ» copies them into the order.
  var DRAFT_BOXES = {
    'f-waybill': 'waybill', 'f-customer': 'customer', 'f-phone': 'phone',
    'f-phone2': 'phone2', 'f-qty': 'qty', 'f-area': 'area',
    'f-address': 'address', 'f-deliveredBy': 'deliveredBy', 'f-note': 'note'
  };

  function liveDraft() {
    if (!draft) return null;
    var d = JSON.parse(JSON.stringify(draft));
    Object.keys(DRAFT_BOXES).forEach(function (id) {
      var el = $(id);
      if (el) d[DRAFT_BOXES[id]] = el.value;
    });
    d.amount = amt === '' ? 0 : Number(amt);
    return d;
  }

  function saveSession() {
    try {
      var sheet = null;
      if (draft && !$('order-sheet').hidden) {
        sheet = { draft: liveDraft(), amount: amt };
      }
      localStorage.setItem(SESSION_KEY, JSON.stringify({ view: view, sheet: sheet, at: Date.now() }));
    } catch (e) {}
  }

  function restoreSession() {
    var s = null;
    try { s = JSON.parse(localStorage.getItem(SESSION_KEY) || 'null'); } catch (e) { s = null; }
    if (!s) return;
    if (s.view && s.view !== view) go(s.view);
    if (s.sheet && s.sheet.draft) {
      var d = s.sheet.draft;
      openOrder(d.id || null, d);
      if (s.sheet.amount) { amt = String(s.sheet.amount); paintAmount(); }
    }
  }

  function go(v) {
    view = v;
    ['home', 'month', 'expenses', 'settings'].forEach(function (k) {
      $('view-' + k).classList.toggle('is-active', k === v);
    });
    Array.prototype.forEach.call(document.querySelectorAll('.tab[data-go]'), function (b) {
      b.classList.toggle('on', b.getAttribute('data-go') === v);
    });
    if (v === 'home') renderHome();
    if (v === 'month') renderMonth();
    if (v === 'expenses') renderExpenses();
    if (v === 'settings') renderSettings();
    window.scrollTo(0, 0);
  }

  /* ---------------- sheets ---------------- */
  function openSheet(id) { $(id).hidden = false; document.body.style.overflow = 'hidden'; }
  function closeSheet(id) { $(id).hidden = true; document.body.style.overflow = ''; }
  function anySheetOpen() {
    return ['order-sheet', 'expense-sheet', 'restore-sheet', 'confirm-sheet', 'photo-sheet',
      'ocr-sheet', 'wn-sheet', 'privacy-sheet', 'license-sheet', 'update-sheet'].some(function (id) { return !$(id).hidden; });
  }

  /* ---------------- order sheet ---------------- */
  var draft = null;
  var lastRep = '', lastDriver = '';   // the two names printed on the sheet

  function paintDeliverPicks() {
    var r = $('deliver-rep'), d = $('deliver-driver');
    if (r) r.textContent = 'المندوب' + (lastRep ? ': ' + lastRep : '');
    if (d) d.textContent = 'السواق' + (lastDriver ? ': ' + lastDriver : '');
  }
  function showDeliverPicks(on) {
    var box = $('deliver-picks');
    if (box) box.hidden = !on;
  }
  function pickDeliveredBy(which) {
    var v = which === 'rep' ? lastRep : lastDriver;
    if (!v) v = which === 'rep' ? 'المندوب' : 'السواق';
    $('f-deliveredBy').value = v;
    showDeliverPicks(false);
  }

  function openOrder(id, preset) {
    var o = id ? S.orders.filter(function (x) { return x.id === id; })[0] : null;
    if (preset) o = null;
    draft = preset ? JSON.parse(JSON.stringify(preset)) : (o ? JSON.parse(JSON.stringify(o)) : {
      id: null, date: dayKey, waybill: '', qty: '', area: '', address: '',
      deliveredBy: '', leader: '', bnotes: '', customer: '', phone: '', phone2: '', amount: 0,
      pay: 'cash', cash: 0, fawry: 0, delivered: true, note: '', photo: '', ts: Date.now()
    });
    if (!draft.photo) draft.photo = '';
    $('order-title').textContent = o ? 'تعديل الأوردر' : 'أوردر جديد';
    $('order-delete').hidden = !o;
    $('f-waybill').value = draft.waybill;
    $('f-customer').value = draft.customer;
    $('f-phone').value = draft.phone || '';
    $('f-phone2').value = draft.phone2 || '';
    $('f-note').value = draft.note;
    $('f-qty').value = draft.qty || '';
    $('f-area').value = draft.area || '';
    $('f-address').value = draft.address || '';
    $('f-deliveredBy').value = draft.deliveredBy || '';
    var more = $('more-box');
    if (more) {
      more.open = !!(draft.qty || draft.area || draft.address
        || draft.deliveredBy);
    }
    amt = draft.amount ? String(draft.amount) : '';
    paintAmount();
    var parts = splitParts(draft);
    $('f-cash').value = parts.cash ? String(parts.cash) : '';
    $('f-fawry').value = parts.fawry ? String(parts.fawry) : '';
    setPay(draft.pay);
    setDelivered(draft.delivered);
    renderPhoto();
    openSheet('order-sheet');
    if (!o) setTimeout(function () { try { $('f-waybill').focus(); } catch (e) {} }, 240);
  }

  var amt = '';
  function paintAmount() {
    $('f-amount').textContent = amt === '' ? '0' : fmtKey(amt);
    if (draft && draft.pay === 'split') rebalanceSplit();
  }
  function fmtKey(s) {
    if (s.indexOf('.') >= 0) {
      var p = s.split('.');
      return Number(p[0] || 0).toLocaleString('en-US') + '.' + (p[1] || '');
    }
    return Number(s || 0).toLocaleString('en-US');
  }
  function keypadPress(k) {
    if (k === 'del') amt = amt.slice(0, -1);
    else if (k === 'clear') amt = '';
    else if (k === '.') { if (amt === '') amt = '0.'; else if (amt.indexOf('.') < 0) amt += '.'; }
    else {
      if (amt.replace('.', '').length >= 9) return;
      if (amt === '0') amt = '';
      if (amt.indexOf('.') >= 0 && amt.split('.')[1].length >= 2) return;
      amt += k;
    }
    paintAmount();
  }
  function setSplitInputs(cash, fawry) {
    $('f-cash').value = cash > 0 ? String(round2(cash)) : '';
    $('f-fawry').value = fawry > 0 ? String(round2(fawry)) : '';
    splitHint();
  }

  /* الفوري بيكمّل النقدي: تكتب واحد والتاني بيتحسب لوحده */
  function rebalanceSplit() {
    var total = round2(num(amt, 0));
    var cash = num($('f-cash').value, 0);
    if (cash > total) cash = total;
    setSplitInputs(cash, total - cash);
  }

  function splitSum() {
    return round2(num($('f-cash').value, 0) + num($('f-fawry').value, 0));
  }

  function splitHint() {
    var h = $('split-hint');
    if (!h) return true;
    var total = round2(num(amt, 0));
    var sum = splitSum();
    if (!total) { h.textContent = 'اكتب قيمة الأوردر الأول فوق.'; h.className = 'hint'; return false; }
    if (Math.abs(sum - total) < 0.005) {
      h.textContent = 'المجموع ' + fmt(sum) + ' ج.م = قيمة الأوردر ✓';
      h.className = 'hint ok';
      return true;
    }
    h.textContent = 'المجموع ' + fmt(sum) + ' ج.م — لازم يساوي قيمة الأوردر ' + fmt(total) + ' ج.م';
    h.className = 'hint bad';
    return false;
  }

  function setPay(p, fromTap) {
    draft.pay = p;
    Array.prototype.forEach.call($('pay-seg').children, function (b) {
      b.classList.toggle('on', b.getAttribute('data-pay') === p);
    });
    var box = $('split-box');
    if (box) box.hidden = (p !== 'split');
    var total = round2(num(amt, 0));
    if (p === 'cash') setSplitInputs(total, 0);
    else if (p === 'fawry') setSplitInputs(0, total);
    else {
      var cash = num($('f-cash').value, total);
      if (cash > total || cash <= 0) cash = total;
      setSplitInputs(cash, total - cash);
      var f = $('f-fawry');
      if (fromTap && f) setTimeout(function () { try { f.focus(); } catch (e) {} }, 140);
    }
  }
  function setDelivered(v) {
    draft.delivered = v;
    var sw = $('delivered-switch');
    sw.classList.toggle('on', v);
    sw.setAttribute('aria-checked', v ? 'true' : 'false');
    $('delivered-note').textContent = v ? 'الأوردر اتحصّل واتسلّم للعميل' : 'لسه مااتسلّمش — مش هيتحسب في التحصيل';
  }
  function phoneOk(v) { return /^01[0-9]{9}$/.test(String(v || '').trim()); }

  function saveOrder() {
    // the mobile is always 11 digits starting 01
    var p1 = $('f-phone').value.trim(), p2 = $('f-phone2').value.trim();
    if (p1 && !phoneOk(p1)) { toast('رقم الفون لازم ١١ رقم ويبدأ بـ٠١'); $('f-phone').focus(); return; }
    if (p2 && !phoneOk(p2)) { toast('رقم الفون التاني لازم ١١ رقم ويبدأ بـ٠١'); $('f-phone2').focus(); return; }
    var amount = round2(num(amt, 0));
    if (!(amount > 0)) { toast('اكتب المبلغ الأول'); return; }
    var cash = 0, fawry = 0;
    if (draft.pay === 'cash') cash = amount;
    else if (draft.pay === 'fawry') fawry = amount;
    else {
      cash = round2(num($('f-cash').value, 0));
      fawry = round2(num($('f-fawry').value, 0));
      if (Math.abs(round2(cash + fawry) - amount) > 0.005) {
        toast('النقدي + الفوري لازم يساوي قيمة الأوردر');
        splitHint();
        return;
      }
    }
    var payload = {
      id: draft.id || uid(),
      date: draft.date,
      waybill: $('f-waybill').value.trim(),
      qty: $('f-qty').value.trim(),
      area: $('f-area').value.trim(),
      address: $('f-address').value.trim(),
      deliveredBy: $('f-deliveredBy').value.trim(),
      leader: (draft && draft.leader) || '',
      bnotes: (draft && draft.bnotes) || '',
      customer: $('f-customer').value.trim(),
      phone: $('f-phone').value.trim(),
      phone2: $('f-phone2').value.trim(),
      amount: amount,
      pay: draft.pay,
      cash: cash,
      fawry: fawry,
      delivered: draft.delivered,
      note: $('f-note').value.trim(),
      photo: draft.photo || '',
      ts: draft.id ? draft.ts : Date.now()
    };
    if (draft.id) {
      S.orders = S.orders.map(function (o) { return o.id === draft.id ? payload : o; });
    } else {
      S.orders.push(payload);
    }
    save();
    cleanupPhotos();
    closeSheet('order-sheet');
    if (view !== 'home') go('home'); else renderHome();
    if (view === 'month') renderMonth();
    toast(draft.id ? 'اتعدّل' : 'اتسجّل ' + fmt(payload.amount) + ' ج.م');
  }
  function deleteOrder() {
    var id = draft && draft.id;
    if (!id) return;
    confirmAsk('حذف الأوردر؟', 'الأوردر هيتشال من اليوم ومن حساب العمولة.', function () {
      var gone = S.orders.filter(function (o) { return o.id === id; })[0];
      if (gone && gone.photo) rememberRemoved(gone.photo);
      S.orders = S.orders.filter(function (o) { return o.id !== id; });
      save(); cleanupPhotos(); closeSheet('order-sheet'); renderHome(); toast('اتحذف');
    });
  }

  /* ---------------- expense sheet ---------------- */
  var xamt = '', xcats = ['بنزين'];
  function openExpense() {
    expDraft = { id: null, date: todayKey(), cat: 'بنزين', note: '' };
    xamt = '';
    $('x-amount').textContent = '0';
    $('x-date').value = todayKey();
    $('x-note').value = '';
    xcats = ['بنزين'];
    paintCats();
    openSheet('expense-sheet');
  }
  function setCat(c) {
    var i = xcats.indexOf(c);
    if (i >= 0) {
      if (xcats.length === 1) return;          // at least one type stays on
      xcats.splice(i, 1);
    } else {
      xcats.push(c);
    }
    paintCats();
  }
  function paintCats() {
    Array.prototype.forEach.call($('x-cats').children, function (b) {
      var c = b.getAttribute('data-cat');
      b.classList.add('multi');
      b.classList.toggle('on', xcats.indexOf(c) >= 0);
    });
  }
  function xPaint() { $('x-amount').textContent = xamt === '' ? '0' : fmtKey(xamt); }
  function xPress(k) {
    if (k === 'del') xamt = xamt.slice(0, -1);
    else if (k === 'clear') xamt = '';
    else if (k === '.') { if (xamt === '') xamt = '0.'; else if (xamt.indexOf('.') < 0) xamt += '.'; }
    else {
      if (xamt.replace('.', '').length >= 9) return;
      if (xamt === '0') xamt = '';
      if (xamt.indexOf('.') >= 0 && xamt.split('.')[1].length >= 2) return;
      xamt += k;
    }
    xPaint();
  }
  function saveExpense() {
    var amount = num(xamt, 0);
    if (!(amount > 0)) { toast('اكتب المبلغ الأول'); return; }
    var d = $('x-date').value || todayKey();
    if (!/^\d{4}-\d{2}-\d{2}$/.test(d)) d = todayKey();
    S.expenses.push({
      id: uid(), date: d, amount: round2(amount), cat: xcats.join(' + '),
      note: $('x-note').value.trim(), ts: Date.now()
    });
    save();
    closeSheet('expense-sheet');
    renderExpenses();
    if (d === dayKey) renderHome();
    toast('اتسجّل مصروف ' + fmt(amount) + ' ج.م');
  }
  function deleteExpense(id) {
    var x = S.expenses.filter(function (e) { return e.id === id; })[0];
    if (!x) return;
    confirmAsk('حذف المصروف؟', fmt(x.amount) + ' ج.م · ' + x.cat, function () {
      S.expenses = S.expenses.filter(function (e) { return e.id !== id; });
      save(); renderExpenses(); renderHome(); toast('اتحذف');
    });
  }

  /* ---------------- reading the strip ----------------
     The page asks the native side to read the stored strip; the answer comes
     back in window.MandoubPhoto.onOcr(token, json). Nothing leaves the phone:
     the two Tesseract models are inside the APK.
  */
  var ocrSeq = 0, ocrBusy = false, ocrTimer = null;

  function ocrAvailable() { return !!(NATIVE && typeof NATIVE.ocr === 'function'); }

  function setReading(msg, busy) {
    var el = $('photo-reading');
    if (!el) return;
    if (!msg) { el.hidden = true; el.textContent = ''; el.classList.remove('busy'); return; }
    el.hidden = false;
    el.textContent = msg;
    el.classList.toggle('busy', !!busy);
  }

  function readPhoto(manual) {
    if (!draft || !draft.photo) return;
    if (!ocrAvailable()) { if (manual) toast('القراءة مش متاحة على النسخة دي'); return; }
    if (ocrBusy) return;
    ocrBusy = true;
    ocrSeq++;
    var tok = 'o' + ocrSeq;
    setReading('بقرأ الصورة…', true);
    try { NATIVE.ocr(draft.photo, tok); }
    catch (e) { ocrBusy = false; setReading('مش عرفت أقرا الصورة — اكتب بإيدك', false); return; }
    clearTimeout(ocrTimer);
    ocrTimer = setTimeout(function () {
      if (ocrBusy) { ocrBusy = false; setReading('القراءة خدت وقت — جرّب تاني', false); }
    }, 60000);
  }

  function openOcr(res) {
    var f = res.fields || res;
    var set = function (id, v) { var el = $(id); if (el) el.value = v || ''; };
    set('ocr-waybill', f.waybill);
    set('ocr-customer', f.name);
    set('ocr-phone', f.phone);
    set('ocr-phone2', f.phone2);
    set('ocr-amount', f.amount);
    set('ocr-qty', f.cartons || f.qty);
    set('ocr-area', f.area);
    set('ocr-address', f.address);
    set('ocr-deliveredBy', draft && draft.deliveredBy ? draft.deliveredBy : '');
    lastRep = f.rep || '';
    lastDriver = f.driver || '';
    paintDeliverPicks();
    // a number the reader was not sure about is filled, but marked
    var unsureMap = { waybill: 'ocr-waybill', amount: 'ocr-amount', cartons: 'ocr-qty',
      phone: 'ocr-phone', phone2: 'ocr-phone2' };
    var unsure = (f && f.unsure) || [];
    var bad = (f && f.bad) || [];
    Object.keys(unsureMap).forEach(function (k) {
      var el = $(unsureMap[k]);
      if (el) el.classList.toggle('unsure', unsure.indexOf(k) >= 0);
      if (el) el.classList.toggle('bad', bad.indexOf(k) >= 0);
    });
    // quick picks for «اسم اللي سلّم»: the names printed on the sheet
    var who = $('ocr-who');
    if (who) {
      who.innerHTML = '';
      var names = [];
      if (f.rep) names.push({ label: 'المندوب', value: f.rep });
      if (f.driver) names.push({ label: 'السواق', value: f.driver });
      names.forEach(function (n) {
        var b = document.createElement('button');
        b.type = 'button';
        b.className = 'chip';
        b.textContent = n.label + ': ' + n.value;
        b.onclick = function () { $('ocr-deliveredBy').value = n.value; };
        who.appendChild(b);
      });
    }
    // the sheet's own summary line
    var sum = $('ocr-sum');
    if (sum) {
      var bits = [];
      if (f.date) bits.push('التاريخ <b>' + esc(f.date) + '</b>');
      if (f.totalBills) bits.push('إجمالي البوالص <b>' + esc(f.totalBills) + '</b>');
      if (f.totalParcels) bits.push('إجمالي الطرود <b>' + esc(f.totalParcels) + '</b>');
      if (f.totalNet) bits.push('إجمالي الصافي <b>' + esc(f.totalNet) + ' ج.م</b>');
      sum.hidden = bits.length === 0;
      sum.innerHTML = bits.length ? bits.join(' · ') : '';
    }
    $('ocr-raw').textContent = res.raw || '';
    $('ocr-raw').hidden = true;
    $('ocr-raw-toggle').textContent = 'شوف النص اللي اتقرأ';
    if (draft && draft.photo) $('ocr-img').src = photoUrl(draft.photo);
    var missing = [];
    if (!f.waybill) missing.push('بوليصة الشحن');
    if (!f.name) missing.push('الاسم');
    if (!f.phone) missing.push('رقم الفون');
    if (!f.amount) missing.push('قيمة المستند');
    var note = '';
    if (res.layout === 'columns') {
      note = 'قرأت الورقة عمود عمود' + (res.cols ? ' (' + res.cols.split('|').join(' · ') + ')' : '') + '. ';
      if (res.rows > 1) {
        note += 'الورقة فيها ' + res.rows + ' سطر، وقريت أول واحد — لو عايز سطر تاني، اقفل واظبط المربع على السطر ده. ';
      }
    } else {
      note = 'مشفتش جدول واضح في الصورة، فقريت النص كله وحاولت أطلّع منه اللي أقدر عليه. ';
    }
    note += missing.length
      ? 'مقدرتش أقرا: ' + missing.join('، ') + '. كمّلها بإيدك، أو عدّل اللي اتقرا.'
      : 'راجع الخانات قبل الحفظ.';
    $('ocr-note').textContent = note;
    openSheet('ocr-sheet');
  }

  function applyOcr() {
    // A cell that failed its rule is red until the rep fixes it: the numbers
    // are not carried into the order behind his back.
    var red = ['ocr-waybill', 'ocr-amount', 'ocr-qty', 'ocr-phone', 'ocr-phone2']
      .filter(function (id) { var el = $(id); return el && el.classList.contains('bad'); });
    if (red.length) {
      var names = { 'ocr-waybill': 'البوليصة', 'ocr-amount': 'القيمة', 'ocr-qty': 'العدد',
        'ocr-phone': 'التليفون', 'ocr-phone2': 'التليفون التاني' };
      toast('راجع ' + red.map(function (id) { return names[id]; }).join(' و')
        + ' الأول — متعلّمة بالأحمر');
      $(red[0]).focus();
      return;
    }
    var setIf = function (id, v) { if (v) $(id).value = v; };
    setIf('f-waybill', $('ocr-waybill').value.trim());
    setIf('f-customer', $('ocr-customer').value.trim());
    setIf('f-phone', $('ocr-phone').value.trim());
    setIf('f-phone2', $('ocr-phone2').value.trim());
    setIf('f-qty', $('ocr-qty').value.trim());
    setIf('f-area', $('ocr-area').value.trim());
    setIf('f-address', $('ocr-address').value.trim());
    setIf('f-deliveredBy', $('ocr-deliveredBy').value.trim());
    var am = $('ocr-amount').value.trim().replace(/,/g, '');
    if (am && Number(am) > 0) { amt = String(Number(am)); paintAmount(); }
    var more = $('more-box');
    if (more && ($('f-area').value || $('f-address').value
      || $('f-deliveredBy').value)) {
      more.open = true;
    }
    closeSheet('ocr-sheet');
    toast('القيم اتكتبت — راجعها قبل الحفظ');
  }

  /* ---------------- photo sheet ---------------- */
  function askPhoto() {
    if (!nativeOk()) { toast('الصور بتشتغل جوه التطبيق بس'); return; }
    if (photoBusy) { toast('استنى الصورة تخلص'); return; }
    openSheet('photo-sheet');
  }
  function pickPhoto(kind) {
    closeSheet('photo-sheet');
    if (!nativeOk()) return;
    photoBusy = true;
    photoToken++;
    var tok = 't' + photoToken;
    try { NATIVE.pick(kind, tok); }
    catch (e) { photoBusy = false; toast('مش عرفت أفتح الكاميرا'); return; }
    clearTimeout(photoTimer);
    photoTimer = setTimeout(function () { photoBusy = false; }, 180000);
  }
  function setDraftPhoto(name) {
    if (!draft || !name) return;
    if (draft.photo && draft.photo !== name) rememberRemoved(draft.photo);
    draft.photo = name;
    refreshPhotoNames();
    renderPhoto();
    toast('الصورة اتضافت');
    setReading('بقرأ الصورة…', true);
    readPhoto(false);
  }
  function clearDraftPhoto() {
    if (!draft) return;
    if (draft.photo) rememberRemoved(draft.photo);
    draft.photo = '';
    renderPhoto();
  }
  function renderPhoto() {
    var name = draft && draft.photo;
    if (!name) setReading('');
    $('photo-add').hidden = !!name;
    $('photo-have').hidden = !name;
    $('photo-missing').hidden = true;
    if (!name) { $('photo-img').removeAttribute('src'); return; }
    var ok = photoExists(name);
    $('photo-open').hidden = !ok;
    $('photo-missing').hidden = ok;
    if (ok) $('photo-img').src = photoUrl(name);
    else $('photo-img').removeAttribute('src');
  }
  function openPhotoView(src) {
    if (!src) return;
    $('photo-view-img').src = src;
    $('photo-view').hidden = false;
    document.body.style.overflow = 'hidden';
  }
  function closePhotoView() {
    $('photo-view').hidden = true;
    $('photo-view-img').removeAttribute('src');
    if (!anySheetOpen()) document.body.style.overflow = '';
  }
  // what the Android side calls when the camera or the gallery answers
  window.MandoubPhoto = {
    onOcr: function (token, res) {
      if (token !== 'o' + ocrSeq) return;
      ocrBusy = false;
      clearTimeout(ocrTimer);
      if (!res || !res.ok) { setReading('مش عرفت أقرا الصورة — اكتب بإيدك', false); return; }
      if (!res.found) { setReading('مفيش حاجة واضحة في الصورة — اكتب بإيدك', false); return; }
      setReading('القراءة جاهزة — راجعها', false);
      try { localStorage.setItem('mandoub.lastocr', JSON.stringify(res)); } catch (e) {}
      openOcr(res);
    },
    onResult: function (token, name, error) {
      photoBusy = false;
      clearTimeout(photoTimer);
      if (token !== 't' + photoToken) return;
      if (error === 'cancel') return;
      if (error) {
        toast(error === 'nocamera' ? 'مفيش كاميرا على الفون'
          : error === 'nogallery' ? 'مفيش تطبيق صور على الفون'
          : 'مش عرفت أحفظ الصورة');
        return;
      }
      setDraftPhoto(name);
    }
  };

  /* ---------------- confirm ---------------- */
  function confirmAsk(title, text, cb) {
    $('confirm-title').textContent = title;
    $('confirm-text').textContent = text || '';
    confirmCb = cb;
    openSheet('confirm-sheet');
  }

  /* ---------------- backup / restore ---------------- */
  function b64enc(str) {
    var bytes = new TextEncoder().encode(str), bin = '';
    for (var i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
    return btoa(bin);
  }
  function b64dec(str) {
    var bin = atob(str), bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return new TextDecoder().decode(bytes);
  }
  function makeBackup() {
    var data = { app: 'mandoub', v: 1, rate: S.rate, orders: S.orders, expenses: S.expenses };
    var code = 'MNDB1.' + b64enc(JSON.stringify(data));
    $('backup-box').value = code;
    $('backup-box').hidden = false;
    $('backup-actions').hidden = false;
    toast('الكود جاهز — احفظه');
  }
  function doRestore() {
    var raw = $('restore-box').value.trim();
    if (!raw) { setRestoreHint('الصق الكود الأول', 'bad'); return; }
    raw = raw.replace(/\s+/g, '');
    if (raw.indexOf('MNDB1.') !== 0) { setRestoreHint('الكود مش من التطبيق ده', 'bad'); return; }
    var data;
    try { data = JSON.parse(b64dec(raw.slice(6))); }
    catch (e) { setRestoreHint('الكود ناقص أو فيه غلط — اتأكد إنك نسخته كله', 'bad'); return; }
    if (!data || !Array.isArray(data.orders)) { setRestoreHint('الكود مش سليم', 'bad'); return; }
    var orders = data.orders.map(cleanOrder).filter(Boolean);
    var expenses = Array.isArray(data.expenses) ? data.expenses.map(cleanExpense).filter(Boolean) : [];
    confirmAsk('استعادة البيانات؟', 'هيتم استبدال اللي على الفون بـ ' + orders.length + ' أوردر و' + expenses.length + ' مصروف.', function () {
      S.rate = num(data.rate, S.rate);
      S.orders = orders; S.expenses = expenses;
      save();
      closeSheet('restore-sheet');
      $('restore-box').value = '';
      setRestoreHint('');
      refreshPhotoNames();
      renderSettings(); renderHome(); renderMonth(); renderExpenses();
      toast('رجعت ' + orders.length + ' أوردر');
    });
  }
  function setRestoreHint(msg, kind) {
    var h = $('restore-hint');
    h.textContent = msg || '';
    h.className = 'hint ' + (kind || '');
  }

  /* ---------------- what's new ---------------- */
  function seenBuild() {
    try { return +(localStorage.getItem('mandoub.seenBuild') || 0); } catch (e) { return 0; }
  }
  function markSeen() {
    try { localStorage.setItem('mandoub.seenBuild', String(BUILD)); } catch (e) {}
  }
  function showWhatsNew() {
    var body = '';
    CHANGELOG.forEach(function (c, idx) {
      if (c.v !== VERSION) return;
      body += '<div class="wn-ver">الإصدار ' + esc(c.v) +
        (idx === 0 ? '<span class="wn-tag">جديد</span>' : '') + '</div>';
      body += '<div class="wn-date">' + esc(c.d) + '</div><ul class="wn-ul">';
      c.items.forEach(function (it) { body += '<li>' + esc(it) + '</li>'; });
      body += '</ul>';
    });
    if (!body) body = '<p class="card-sub">مفيش تفاصيل مسجّلة للنسخة دي.</p>';
    $('wn-body').innerHTML = body;
    openSheet('wn-sheet');
    markSeen();
  }
  function maybeWhatsNew() {
    var seen = seenBuild();
    if (seen >= BUILD) return;
    var fresh = true;
    try { fresh = !localStorage.getItem(STORE); } catch (e) {}
    if (fresh || !seen) { markSeen(); return; }   // a new install, not an update
    setTimeout(showWhatsNew, 1400);
  }

  /* ---------------- updates ----------------
     One small version.json, read when the rep presses «تحقق» or once, quietly,
     when the app opens. If there is a newer build the banner on the home
     screen and the settings button both start a real download inside the app,
     show the progress, and hand the APK to the phone's installer.
  */
  var upInfo = null, upBusy = false, upState = 'idle', upPct = 0;
  /* shown once per launch: «إلغاء» closes it now, and it is back next time */
  var updSeen = false;

  function updateBridge() {
    return (NATIVE && typeof NATIVE.checkUpdate === 'function') ? NATIVE : null;
  }
  function updateHint(msg, kind) {
    var h = $('update-hint');
    if (!h) return;
    h.textContent = msg || '';
    h.className = 'hint ' + (kind || '');
  }
  function setBar(pct) {
    var bar = $('update-bar');
    if (!bar) return;
    if (pct == null) { bar.hidden = true; return; }
    bar.hidden = false;
    var fill = $('update-bar-fill');
    if (fill) fill.style.width = Math.max(0, Math.min(100, pct)) + '%';
  }
  function bannerText(msg) {
    var t = $('update-banner-text');
    if (t) t.textContent = msg;
  }
  /* The one button in the settings that always does the next right thing. */
  function paintUpdate() {
    var b = $('update-download');
    if (!b) return;
    var v = (upInfo && upInfo.version) ? upInfo.version : '';
    b.hidden = false;
    b.disabled = false;
    if (upState === 'downloading') {
      b.textContent = 'جاري تنزيل التحديث';
      b.disabled = true;
    } else if (upState === 'ready') {
      b.textContent = 'ثبّت النسخة الجديدة';
    } else if (upState === 'permission') {
      b.textContent = 'اسمح بالتثبيت وكمّل';
    } else if (upState === 'failed') {
      b.textContent = 'جرّب تاني';
    } else if (upInfo && upInfo.newer) {
      b.textContent = 'نزّل النسخة ' + v;
    } else {
      b.hidden = true;
    }
  }
  function updateAction() {
    if (!updateBridge()) { updateHint('التحديث بيتحقق منه جوه التطبيق بس', 'bad'); return; }
    if (upState === 'ready' || upState === 'permission') {
      try { NATIVE.installUpdate(); } catch (e) { updateHint('مش قادر أفتح شاشة التثبيت', 'bad'); }
      return;
    }
    startUpdate();
  }
  function checkUpdate(manual) {
    if (!updateBridge()) { if (manual) updateHint('التحديث بيتحقق منه جوه التطبيق بس', 'bad'); return; }
    if (upBusy) return;
    upBusy = true;
    if (manual) updateHint('بتأكد من آخر نسخة…');
    try { NATIVE.checkUpdate(); }
    catch (e) { upBusy = false; if (manual) updateHint('مش عرفت أتأكد من التحديث', 'bad'); }
  }
  function showUpdateDialog() {
    if (!upInfo || !upInfo.newer) return;
    var v = $('upd-version');
    if (v) v.textContent = upInfo.version || '';
    var box = $('upd-items');
    if (box) {
      var items = (upInfo.items && upInfo.items.length) ? upInfo.items : null;
      if (!items && upInfo.notes) items = [upInfo.notes];
      box.innerHTML = (items || []).map(function (t) {
        return '<li>' + esc(t) + '</li>';
      }).join('');
    }
    var hint = $('upd-hint');
    if (hint) { hint.textContent = ''; hint.className = 'hint'; }
    var bar = $('upd-bar');
    if (bar) bar.hidden = true;
    var go = $('upd-go');
    if (go) { go.textContent = 'تحديث'; go.disabled = false; }
    openSheet('update-sheet');
  }

  function showUpdateBanner() {
    var b = $('update-banner');
    if (!b) return;
    if (!upInfo || !upInfo.newer) { b.hidden = true; return; }
    b.hidden = false;
    bannerText('فيه نسخة جديدة ' + (upInfo.version || '') + ' — دوس تنزّلها');
  }
  function startUpdate() {
    if (!updateBridge()) return;
    if (!upInfo || !upInfo.apk) { updateHint('مفيش لينك تحديث. جرّب «تحقق» تاني.', 'bad'); return; }
    if (upState === 'downloading') return;
    upState = 'downloading';
    upPct = 0;
    setBar(0);
    updateHint('بنزّل النسخة ' + (upInfo.version || '') + '…');
    bannerText('بنزّل النسخة… 0%');
    paintUpdate();
    try { NATIVE.startUpdate(upInfo.apk, upInfo.version || ''); }
    catch (e) {
      upState = 'failed';
      updateHint('مش عرفت أبدأ التنزيل. جرّب تاني.', 'bad');
      paintUpdate();
    }
  }
  window.MandoubUpdate = {
    onCheck: function (res) {
      upBusy = false;
      if (!res || !res.ok) {
        if (upState === 'downloading') return;
        updateHint('مفيش نت دلوقتي. جرّب تاني وانت متصل.', 'bad');
        return;
      }
      upInfo = res;
      if (res.newer) {
        upState = 'idle';
        updateHint('فيه نسخة جديدة ' + (res.version || '') + ' — نزّلها من هنا.', 'ok');
        showUpdateBanner();
        if (!updSeen) { updSeen = true; showUpdateDialog(); }
      } else {
        upState = 'idle';
        updateHint('انت على آخر إصدار (' + VERSION + ')', 'ok');
        var b = $('update-banner');
        if (b) b.hidden = true;
      }
      paintUpdate();
    },
    onProgress: function (pct) {
      upState = 'downloading';
      upPct = pct;
      setBar(pct);
      updateHint(pct + '%');
      bannerText('بنزّل النسخة… ' + pct + '%');
      var bar = $('upd-bar'), fill = $('upd-bar-fill'), hint = $('upd-hint'), go = $('upd-go');
      if (bar) bar.hidden = false;
      if (fill) fill.style.width = Math.max(0, Math.min(100, pct)) + '%';
      if (hint) { hint.textContent = 'بنزّل النسخة… ' + pct + '%'; hint.className = 'hint'; }
      if (go) { go.textContent = 'بنزّل…'; go.disabled = true; }
      paintUpdate();
    },
    onReady: function () {
      upState = 'ready';
      setBar(100);
      updateHint('النسخة نزلت — دوس «ثبّت النسخة الجديدة».', 'ok');
      bannerText('النسخة نزلت — كمّل التثبيت');
      var hint = $('upd-hint'), go = $('upd-go'), bar = $('upd-bar'), fill = $('upd-bar-fill');
      if (bar) bar.hidden = false;
      if (fill) fill.style.width = '100%';
      if (hint) { hint.textContent = 'النسخة نزلت — دوس «تثبيت».'; hint.className = 'hint ok'; }
      if (go) { go.textContent = 'تثبيت'; go.disabled = false; }
      paintUpdate();
    },
    onNeedPermission: function () {
      upState = 'permission';
      updateHint('التثبيت محتاج إذن: من الإعدادات اللي هتفتح، اسمح للمندوب بتثبيت التطبيقات وارجع.', 'bad');
      var hint = $('upd-hint'), go = $('upd-go');
      if (hint) { hint.textContent = 'اسمح للمندوب بتثبيت التطبيقات من الإعدادات، وارجع للتطبيق وكمّل.'; hint.className = 'hint bad'; }
      if (go) { go.textContent = 'كمّل التثبيت'; go.disabled = false; }
      paintUpdate();
    },
    onFailed: function (msg) {
      upState = 'failed';
      setBar(null);
      updateHint(msg || 'التنزيل وقف. جرّب تاني.', 'bad');
      bannerText('التنزيل وقف — دوس جرّب تاني');
      var hint = $('upd-hint'), go = $('upd-go'), bar = $('upd-bar');
      if (bar) bar.hidden = true;
      if (hint) { hint.textContent = msg || 'التنزيل وقف. جرّب تاني.'; hint.className = 'hint bad'; }
      if (go) { go.textContent = 'جرّب تاني'; go.disabled = false; }
      paintUpdate();
    }
  };

  /* ---------------- links ----------------
     The page never navigates: the only outside place it opens is WhatsApp,
     through the app's own bridge.
  */
  function openOutside(url) {
    if (NATIVE && typeof NATIVE.openLink === 'function') {
      try { NATIVE.openLink(url); return; } catch (e) {}
    }
    try { window.open(url, '_blank'); } catch (e) {}
  }
  /* كل زرار واتساب بيفتح المحادثة برسالة جاهزة، ما عدا «اقترح فكرة أو ميزة» */
  var WA_NUMBER = '201026458542';
  var WA_GREETING = 'السلام عليكم ورحمة الله وبركاته';
  function waLink(msg) {
    return 'https://wa.me/' + WA_NUMBER + (msg ? '?text=' + encodeURIComponent(msg) : '');
  }
  function contactMe() { openOutside(waLink(WA_GREETING)); }
  function suggestIdea() {
    var msg = 'فكرة أو ميزة في تطبيق المندوب: ';
    openOutside(waLink(msg));
  }

  /* ---------------- splash ---------------- */
  function hideSplash() {
    var sp = $('splash');
    if (!sp || sp.classList.contains('hide')) return;
    sp.classList.add('hide');
    setTimeout(function () { sp.style.display = 'none'; }, 520);
  }

  /* ---------------- toast ---------------- */
  var toastTimer = null;
  function toast(msg) {
    var t = $('toast');
    t.textContent = msg;
    t.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.hidden = true; }, 1900);
  }
  function esc(s) {
    return String(s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  /* ---------------- wiring ---------------- */
  function wire() {
    document.addEventListener('visibilitychange', function () {
      if (document.visibilityState === 'hidden') saveSession();
    });
    window.addEventListener('pagehide', saveSession);
    ['f-waybill', 'f-customer', 'f-phone', 'f-phone2', 'f-qty', 'f-area', 'f-address',
      'f-deliveredBy', 'f-note'].forEach(function (id) {
      var el = $(id);
      if (el) el.addEventListener('input', function () { if (draft) saveSession(); });
    });
    ['f-phone', 'f-phone2'].forEach(function (id) {
      var el = $(id);
      if (!el) return;
      el.setAttribute('maxlength', '11');
      el.addEventListener('input', function () {
        var v = el.value.replace(/[^0-9]/g, '').slice(0, 11);
        if (v !== el.value) el.value = v;
      });
    });
    ['ocr-waybill', 'ocr-amount', 'ocr-qty', 'ocr-phone', 'ocr-phone2'].forEach(function (id) {
      var el = $(id);
      if (el) el.addEventListener('input', function () {
        el.classList.remove('unsure');
        el.classList.remove('bad');
      });
    });
    // tabs
    Array.prototype.forEach.call(document.querySelectorAll('[data-go]'), function (b) {
      b.addEventListener('click', function () { go(b.getAttribute('data-go')); });
    });
    on('tab-add', 'click', function () { openOrder(null); });

    // day navigation
    on('prev-day', 'click', function () { dayKey = addDays(dayKey, -1); renderHome(); });
    on('next-day', 'click', function () {
      if (dayKey >= todayKey()) return;
      dayKey = addDays(dayKey, 1); renderHome();
    });
    on('home-date', 'click', function () {
      if (dayKey === todayKey()) return;
      dayKey = todayKey();
      renderHome();
    });

    // month navigation
    on('prev-month', 'click', function () {
      monthDate = new Date(monthDate.getFullYear(), monthDate.getMonth() - 1, 1); renderMonth();
    });
    on('next-month', 'click', function () {
      var n = new Date(monthDate.getFullYear(), monthDate.getMonth() + 1, 1);
      if (n > new Date()) return;
      monthDate = n; renderMonth();
    });

    // lists
    on('order-list', 'click', function (e) {
      var el = e.target.closest('[data-order]');
      if (el) openOrder(el.getAttribute('data-order'));
    });
    on('month-list', 'click', function (e) {
      var el = e.target.closest('[data-day]');
      if (el) { dayKey = el.getAttribute('data-day'); go('home'); }
    });
    on('expense-list', 'click', function (e) {
      var el = e.target.closest('[data-expense]');
      if (el) deleteExpense(el.getAttribute('data-expense'));
    });

    // order sheet
    on('order-close', 'click', closeOrderSheet);
    on('order-save', 'click', saveOrder);
    on('f-deliveredBy', 'focus', function () { paintDeliverPicks(); showDeliverPicks(true); });
    on('f-deliveredBy', 'click', function () { paintDeliverPicks(); showDeliverPicks(true); });
    on('f-deliveredBy', 'touchstart', function () { paintDeliverPicks(); showDeliverPicks(true); });
    on('deliver-rep', 'click', function () { pickDeliveredBy('rep'); });
    on('deliver-driver', 'click', function () { pickDeliveredBy('driver'); });
    on('order-delete', 'click', deleteOrder);
    on('keypad', 'click', function (e) {
      var b = e.target.closest('[data-k]'); if (b) keypadPress(b.getAttribute('data-k'));
    });
    on('pay-seg', 'click', function (e) {
      var b = e.target.closest('[data-pay]'); if (b) setPay(b.getAttribute('data-pay'), true);
    });
    on('delivered-switch', 'click', function () { setDelivered(!draft.delivered); });

    // photo of the order
    on('photo-add', 'click', askPhoto);
    on('photo-replace', 'click', askPhoto);
    on('photo-remove', 'click', clearDraftPhoto);
    on('photo-camera', 'click', function () { pickPhoto('camera'); });
    on('photo-gallery', 'click', function () { pickPhoto('gallery'); });
    on('photo-close', 'click', function () { closeSheet('photo-sheet'); });
    on('photo-read', 'click', function () { readPhoto(true); });
    on('ocr-close', 'click', function () { closeSheet('ocr-sheet'); });
    on('ocr-skip', 'click', function () { closeSheet('ocr-sheet'); });
    on('ocr-use', 'click', applyOcr);
    // دوس على سطر الإصدار تنسخ آخر قراءة (للدعم فقط)
    on('about-version-line', 'click', function () {
      var raw = '';
      try { raw = localStorage.getItem('mandoub.lastocr') || ''; } catch (e) {}
      if (!raw) { toast('مفيش قراءة محفوظة'); return; }
      try {
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(raw);
        } else {
          var t = document.createElement('textarea');
          t.value = raw; document.body.appendChild(t); t.select();
          document.execCommand('copy'); document.body.removeChild(t);
        }
        toast('آخر قراءة اتنسخت');
      } catch (e) { toast('مش عرفت أنسخ'); }
    });
    on('ocr-raw-toggle', 'click', function () {
      var raw = $('ocr-raw');
      raw.hidden = !raw.hidden;
      $('ocr-raw-toggle').textContent = raw.hidden ? 'شوف النص اللي اتقرأ' : 'اقفل النص';
    });
    on('photo-open', 'click', function () {
      if (draft && draft.photo) openPhotoView(photoUrl(draft.photo));
    });
    on('photo-view', 'click', closePhotoView);
    on('photo-view-close', 'click', closePhotoView);
    on('photo-img', 'error', function () {
      if (!draft || !draft.photo) return;
      $('photo-open').hidden = true;
      $('photo-missing').hidden = false;
    });

    // expense sheet
    on('add-expense', 'click', openExpense);
    on('exp-close', 'click', function () { closeSheet('expense-sheet'); });
    on('exp-save', 'click', saveExpense);
    on('x-keypad', 'click', function (e) {
      var b = e.target.closest('[data-k]'); if (b) xPress(b.getAttribute('data-k'));
    });
    on('x-cats', 'click', function (e) {
      var b = e.target.closest('[data-cat]'); if (b) setCat(b.getAttribute('data-cat'));
    });

    // settings
    on('save-rate', 'click', function () {
      var v = num($('rate-input').value, NaN);
      if (!isFinite(v) || v < 0 || v > 100) { rateHint('اكتب رقم بين 0 و 100', 'bad'); return; }
      S.rate = round2(v); save();
      renderHome(); renderMonth(); rateHint('اتحفظت ✓', 'ok');
      setTimeout(rateHint, 1600);
      toast('نسبة العمولة ' + S.rate + ' لكل 1000');
    });
    on('whatsnew-open', 'click', showWhatsNew);
    on('wn-close', 'click', function () { closeSheet('wn-sheet'); });
    on('wn-ok', 'click', function () { closeSheet('wn-sheet'); });
    on('privacy-open', 'click', function () { openSheet('privacy-sheet'); });
    on('license-open', 'click', function () { openSheet('license-sheet'); });
    on('license-close', 'click', function () { closeSheet('license-sheet'); });
    on('license-ok', 'click', function () { closeSheet('license-sheet'); });
    on('wa-contact', 'click', contactMe);
    on('license-wa', 'click', contactMe);
    on('privacy-wa', 'click', contactMe);
    on('suggest-idea', 'click', suggestIdea);
    on('f-cash', 'input', function () {
      var total = round2(num(amt, 0));
      var cash = Math.max(0, Math.min(total, num($('f-cash').value, 0)));
      $('f-fawry').value = cash < total ? String(round2(total - cash)) : '';
      splitHint();
    });
    on('f-fawry', 'input', function () {
      var total = round2(num(amt, 0));
      var fawry = Math.max(0, Math.min(total, num($('f-fawry').value, 0)));
      $('f-cash').value = fawry < total ? String(round2(total - fawry)) : '';
      splitHint();
    });
    on('privacy-close', 'click', function () { closeSheet('privacy-sheet'); });
    on('privacy-ok', 'click', function () { closeSheet('privacy-sheet'); });
    on('check-update', 'click', function () { checkUpdate(true); });
    on('update-download', 'click', updateAction);
    var tbtns = document.querySelectorAll('[data-theme-toggle]');
    for (var ti = 0; ti < tbtns.length; ti++) tbtns[ti].addEventListener('click', toggleTheme);
    on('upd-go', 'click', updateAction);
    on('upd-cancel', 'click', function () { closeSheet('update-sheet'); });
    on('update-banner', 'click', function () {
      go('settings');
      if (upState === 'idle' && upInfo && upInfo.newer) startUpdate();
      else updateAction();
    });
    on('splash', 'click', hideSplash);
    on('export-orders', 'click', exportOrders);
    on('lock-open', 'click', function () {
      if (LK.on) {
        confirmAsk('تقفل قفل التطبيق؟', 'هتشيل الرقم السري، والتطبيق هيفتح على طول.', function () {
          LK.on = false; LK.hash = ''; saveLock(); paintLockLines(); toast('القفل اتشال');
        });
      } else {
        showLock('set');
      }
    });
    on('backup-now', 'click', function () {
      if (!S.orders.length) { toast('مفيش أوردرات تتحفظ'); return; }
      if (!(NATIVE && NATIVE.saveBackup)) { toast('النسخة التلقائية على الفون بس'); return; }
      autoBackup(true);
    });
    on('lock-go', 'click', lockGo);
    on('lock-fp', 'click', lockFingerprint);
    on('lock-forgot', 'click', lockForgot);
    on('lock-input', 'keydown', function (e) { if (e.key === 'Enter') lockGo(); });
    on('intro-next', 'click', introNext);
    on('intro-skip', 'click', endIntro);
    on('privacy-web', 'click', function (e) {
      if (e && e.preventDefault) e.preventDefault();
      var url = 'https://ismail7-create.github.io/Ismail/mandoub/privacy.html';
      if (NATIVE && NATIVE.openLink) NATIVE.openLink(url);
      else window.open(url, '_blank');
    });
    on('make-backup', 'click', makeBackup);
    on('copy-code', 'click', function () {
      var txt = $('backup-box').value;
      if (!txt) return;
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(txt).then(function () { toast('اتنسخ ✓'); },
          function () { selectBox($('backup-box')); });
      } else selectBox($('backup-box'));
    });
    on('restore-open', 'click', function () { setRestoreHint(''); openSheet('restore-sheet'); });
    on('restore-close', 'click', function () { closeSheet('restore-sheet'); });
    on('restore-do', 'click', doRestore);
    on('wipe-open', 'click', function () {
      confirmAsk('مسح كل البيانات؟', 'كل الأوردرات والمصاريف هتتمسح من الفون. لو محتاجها، اعمل كود نسخة احتياطية الأول.', function () {
        S.orders = []; S.expenses = []; save();
        renderHome(); renderMonth(); renderExpenses();
        toast('اتمسحت كل البيانات');
      });
    });

    // confirm
    on('confirm-no', 'click', function () { confirmCb = null; closeSheet('confirm-sheet'); });
    on('confirm-yes', 'click', function () {
      var cb = confirmCb; confirmCb = null;
      closeSheet('confirm-sheet');
      if (cb) setTimeout(cb, 60);
    });

    // backdrop taps
    ['order-sheet', 'expense-sheet', 'restore-sheet', 'confirm-sheet', 'photo-sheet',
      'ocr-sheet', 'wn-sheet', 'privacy-sheet', 'license-sheet', 'update-sheet'].forEach(function (id) {
      var bd = $(id);
      if (!bd) return;
      bd.addEventListener('click', function (e) {
        if (e.target !== bd || id === 'confirm-sheet') return;
        if (id === 'order-sheet') closeOrderSheet(); else closeSheet(id);
      });
    });
  }
  function selectBox(el) { el.focus(); el.select(); try { document.execCommand('copy'); toast('اتنسخ ✓'); } catch (e) {} }

  /* ---------------- android back ---------------- */
  window.__onBack = function () {
    if (!$('photo-view').hidden) { closePhotoView(); return true; }
    if (!$('ocr-sheet').hidden) { closeSheet('ocr-sheet'); return true; }
    if (!$('wn-sheet').hidden) { closeSheet('wn-sheet'); return true; }
    if (!$('privacy-sheet').hidden) { closeSheet('privacy-sheet'); return true; }
    if (!$('license-sheet').hidden) { closeSheet('license-sheet'); return true; }
    if (!$('update-sheet').hidden) { closeSheet('update-sheet'); return true; }
    if (!$('confirm-sheet').hidden) { closeSheet('confirm-sheet'); return true; }
    if (!$('order-sheet').hidden) { closeOrderSheet(); return true; }
    if (!$('expense-sheet').hidden) { closeSheet('expense-sheet'); return true; }
    if (!$('restore-sheet').hidden) { closeSheet('restore-sheet'); return true; }
    if (!$('photo-sheet').hidden) { closeSheet('photo-sheet'); return true; }
    if (view !== 'home') { go('home'); return true; }
    return false;
  };

  /* ---------------- start ----------------
     Nothing here is allowed to keep the app on the splash: each step is on
     its own, and the splash also fades by CSS alone.
  */
  function step(fn) { try { fn(); } catch (e) { } }

  function boot() {
    step(function () { applyTheme(storedTheme() || systemTheme(), false); });
    step(load);
    step(refreshPhotoNames);
    step(wire);
    step(function () { go('home'); });
    step(function () { setTimeout(hideSplash, 2400); });
    step(maybeWhatsNew);
    step(restoreSession);
    step(maybeLock);
    step(function () { setTimeout(showIntro, 300); });
    step(function () { setTimeout(function () { autoBackup(false); }, 1500); });
    // the update check is never on the way in: it runs later, in the
    // background, and goes quiet when there is no network
    step(function () {
      setTimeout(function () { try { checkUpdate(false); } catch (e) {} }, 3500);
    });
  }

  window.onerror = function () {
    try { hideSplash(); } catch (e) {}
    return false;
  };

  boot();

  // for the build's screenshot harness and for quick debugging
  window.Mandoub = {
    go: go, openOrder: openOrder, openExpense: openExpense,
    state: function () { return S; },
    photo: function (name) { setDraftPhoto(name); },
    lockState: function () { return { on: !!LK.on, unlocked: unlocked }; },
    lockNow: function () { unlocked = false; showLock('unlock'); },
    csv: function () { return ordersCsv(); },
    save: saveSession,
    restore: restoreSession,
    reload: function () { load(); renderHome(); renderMonth(); renderExpenses(); renderSettings(); }
  };
})();
