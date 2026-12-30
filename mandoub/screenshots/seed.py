#!/usr/bin/env python3
"""Builds the throw-away screenshot harness: a copy of the app's assets in a
temp folder, plus a seed.js that fills localStorage with sample orders and
jumps to one screen. Nothing here ships inside the APK.

    python3 screenshots/seed.py [outdir]      # default /tmp/mandoub-shots
"""
import datetime, json, os, shutil, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "app", "src", "main", "assets")
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/mandoub-shots"

TODAY = datetime.date.today()
PEOPLE = ["أحمد سيد", "محمد عبد الله", "هدى فتحي", "مصطفى كامل", "سارة إبراهيم",
          "عمرو حسن", "نادية رشاد", "خالد فؤاد", "إيمان صابر", "طارق منصور",
          "ياسمين علي", "حسن الشريف", "مروة أنور", "شريف عادل", "سمير جابر",
          "أميرة لطفي"]
POOL = [1250, 1450, 980, 2100, 1760, 2340, 890, 1620, 1980, 1150, 2480, 1340, 720, 1890, 2650]


def iso(d):
    return d.isoformat()


orders, expenses = [], []


def order(day, wb, who, amount, pay="cash", delivered=True, note="", cash=None, fawry=None):
    o = {
        "id": "o%d%s" % (day.day, wb), "date": iso(day), "waybill": str(wb),
        "customer": who, "amount": amount, "pay": pay, "delivered": delivered,
        "note": note,
        "ts": int(datetime.datetime(day.year, day.month, day.day, 9, 0).timestamp()) + len(orders) * 60,
    }
    if cash is not None:
        o["cash"] = cash
    if fawry is not None:
        o["fawry"] = fawry
    orders.append(o)


def expense(day, amount, cat, note):
    expenses.append({
        "id": "x%d%s%d" % (day.day, cat, amount), "date": iso(day), "amount": amount,
        "cat": cat, "note": note,
        "ts": int(datetime.datetime(day.year, day.month, day.day, 8, 0).timestamp()) + len(expenses) * 30,
    })


wb = 45231
# --- today: a full day, one order still undelivered, two paid on the machine
today_people = PEOPLE[:14]
for i, who in enumerate(today_people):
    amount = [1950, 1040, 3600, 780, 2750, 1520, 960, 1800, 1390, 3250, 2120, 1280, 2640, 3070][i]
    if i == 6:
        order(TODAY, wb, who, amount, "split", True, "دفع جزء كاش وجزء على الماكينة",
              cash=820, fawry=amount - 820)
        orders[-1]["ts"] += 100000  # يبان أول واحد في القايمة في السكرين شوت
    else:
        order(TODAY, wb, who, amount,
              "fawry" if i in (2, 4) else "cash",
              i != 9,
              "العميل طلب التأجيل لبعد العصر" if i == 9 else "")
    wb += 1
# the last order of the day carries a photo, so the top card shows the thumbnail
orders[-1]["photo"] = "demo.jpg"

expense(TODAY, 25, "أكل", "فطار في الطريق")
expense(TODAY, 20, "مواصلات", "توك توك")

# --- the days before: same kind of volume, so the month screen adds up
for back in range(1, 8):
    day = TODAY - datetime.timedelta(days=back)
    count = 12 + (back % 4)
    for i in range(count):
        amount = POOL[(i * 3 + back) % len(POOL)]
        order(day, wb, PEOPLE[(i + back) % len(PEOPLE)], amount,
              "fawry" if (i + back) % 5 == 0 else "cash", True)
        wb += 1
    expense(day, 35, "أكل", "غدا")
    if back % 2:
        expense(day, 20, "مواصلات", "مشوار للفرع")
    if back == 3:
        expense(day, 60, "بنزين", "تفويلة صغيرة")

data = {"rate": 4, "orders": orders, "expenses": expenses}

SEED = """(function(){
  // stand-in for the Android bridge, with one photo already "on the phone"
  window.MandoubNative = {
    photoDirUrl: function(){ return 'photos/'; },
    listPhotos: function(){ return '[\\"demo.jpg\\"]'; },
    pick: function(){},
    deletePhoto: function(){},
    // the stand-in reading of the demo strip: the new cell-by-cell shape
    ocr: function(name, tok){
      if (window.__ocrOverride) {
        var r = window.__ocrOverride;
        setTimeout(function(){ window.MandoubPhoto.onOcr(tok, r); }, 20);
        return;
      }
      setTimeout(function(){
        window.MandoubPhoto.onOcr(tok, {ok:true, found:true, layout:'columns',
          cols:'بوليصة الشحن|قيمة المستند|عدد الكراتين|الإسم|المنطقة|العنوان|التليفون|ملاحظات البوليصة',
          rows:14,
          fields:{waybill:'100316112146', amount:'5005.05',
            cartons:'1', name:'غاده رجب محمود محمد',
            area:'المقطم', address:'المقطم الهضبة الوسطى الحي الثاني طلعت السلايب عند مسجد قوره الاتصال قبلها بنص ساعه',
            phone:'01130522683', phone2:'01130522683',
            notes:'ممكن يجي لي يوم الاربعاء', date:'2026-12-30',
            rep:'محمد حميد صالح عبدالله', driver:'حسين حسن حسين',
            totalNet:'59190.00', totalBills:'49', totalParcels:'64',
            unsure:['amount']},
          conf:{waybill:88, amount:91, phone:93, name:74},
          waybill:'100316112146', name:'شحنة رجب محمود محمد', phone:'01130522683',
          amount:'5005.05',
          raw:'بوليصة الشحن 100316112146 قيمة المستند 5005.05 الاسم شحنة رجب محمود محمد التليفون 01130522683'});
      }, 120);
    },
    checkUpdate: function(){
      setTimeout(function(){
        window.MandoubUpdate.onCheck({ok:true, version:'9.9.9', build:99,
          apk:'https://example.invalid/Mandoub-9.9.9.apk', notes:'نسخة تجريبية', items:[], newer:true});
      }, 20);
    },
    startUpdate: function(){
      setTimeout(function(){ window.MandoubUpdate.onProgress('42'); }, 30);
    },
    installUpdate: function(){},
    // export / backup / lock, as the real bridge does it
    saveFile: function(name, text){
      window.__exported = {name:name, size:(text||'').length, head:(text||'').slice(0,40)};
      setTimeout(function(){ window.MandoubExport.onResult('{"ok":true}'); }, 20);
    },
    saveBackup: function(name, text){
      window.__backedUp = {name:name, size:(text||'').length};
      setTimeout(function(){ window.MandoubExport.onBackup('Downloads/' + name); }, 20);
    },
    hasFingerprint: function(){ return true; },
    askFingerprint: function(){
      setTimeout(function(){ window.MandoubLock.onFingerprint(true); }, 30);
    },
    openLink: function(u){ window.__openedLink = u; }
  };
  var DATA = %s;
  try { localStorage.setItem('mandoub.v1', JSON.stringify(DATA)); } catch(e){}
  var qs = new URLSearchParams(location.search);
  var shot = qs.get('shot') || 'home';
  /* the shot URL can pick the theme: ?theme=dark */
  var qtheme = qs.get('theme');
  try { if (qtheme === 'dark' || qtheme === 'light') localStorage.setItem('mandoub.theme', qtheme); } catch(e){}
  function press(sel, keys){ keys.forEach(function(k){
      var b = document.querySelector(sel + ' [data-k="' + k + '"]'); if (b) b.click(); }); }
  function run(){
    // tap the start screen instead of hiding it by hand: if its handler is
    // missing the shot shows the splash and the breakage is visible
    var sp = document.getElementById('splash');
    if (sp && shot !== 'splash') sp.click();
    if (shot === 'ocr') {
      document.getElementById('tab-add').click();
      setTimeout(function(){
        if (window.Mandoub && window.Mandoub.photo) window.Mandoub.photo('demo.jpg');
      }, 120);
    } else if (shot === 'whatsnew') {
      document.querySelector('[data-go="settings"]').click();
      setTimeout(function(){ document.getElementById('whatsnew-open').click(); }, 120);
    } else if (shot === 'privacy-end') {
      setTimeout(function(){ document.getElementById('privacy-open').click(); }, 120);
      setTimeout(function(){
        var sb = document.querySelector('#privacy-sheet .sheet-body');
        if (sb) sb.scrollTop = sb.scrollHeight;
      }, 400);
      setTimeout(function(){
        var sb = document.querySelector('#privacy-sheet .sheet-body');
        if (sb) sb.scrollTop = sb.scrollHeight;
      }, 1200);
    } else if (shot === 'license') {
      document.querySelector('[data-go="settings"]').click();
      setTimeout(function(){ document.getElementById('license-open').click(); }, 120);
      setTimeout(function(){
        var sb = document.querySelector('#license-sheet .sheet-body');
        if (sb) sb.scrollTop = sb.scrollHeight;
      }, 700);
    } else if (shot === 'privacy') {
      document.querySelector('[data-go="settings"]').click();
      setTimeout(function(){ document.getElementById('privacy-open').click(); }, 120);
    } else if (shot === 'splash') {
      var showSplash = function () {
        var el = document.getElementById('splash');
        if (!el) return;
        el.classList.remove('hide');
        el.style.display = ''; el.style.opacity = '1'; el.style.visibility = 'visible';
        el.style.animation = 'none';
      };
      showSplash();
      setTimeout(showSplash, 900);
      setTimeout(showSplash, 2000);
      setTimeout(showSplash, 3200);
    } else if (shot === 'more') {
      document.getElementById('tab-add').click();
      setTimeout(function(){
        document.getElementById('f-waybill').value = '100316112146';
        document.getElementById('f-customer').value = 'شحنة رجب محمود محمد';
        document.getElementById('f-qty').value = '1';
        document.getElementById('f-area').value = '1';
        document.getElementById('f-address').value = 'النقاهي الهضبة الوسطى الحي الثاني طلعت السلايب';
        document.getElementById('f-deliveredBy').value = 'محمد حميد صالح عبدالله';
        document.getElementById('f-leader').value = '01096033';
        var m = document.getElementById('more-box');
        if (m) m.open = true;
      }, 150);
      setTimeout(function(){
        var sb = document.querySelector('#order-sheet .sheet-body');
        if (sb) sb.scrollTop = sb.scrollHeight;
      }, 600);
    } else if (shot === 'add') {
      document.getElementById('tab-add').click();
      setTimeout(function(){
        document.getElementById('f-waybill').value = '45231';
        document.getElementById('f-customer').value = 'أحمد سيد';
        press('#keypad', ['1','2','5','0']);
      }, 120);
    } else if (shot === 'edit') {
      setTimeout(function(){ var r = document.querySelector('#order-list [data-order]'); if (r) r.click(); }, 100);
    } else if (shot === 'add-photo') {
      document.getElementById('tab-add').click();
      setTimeout(function(){
        document.getElementById('f-waybill').value = '45231';
        document.getElementById('f-customer').value = 'أحمد سيد';
        press('#keypad', ['1','9','5','0']);
        if (window.Mandoub && window.Mandoub.photo) window.Mandoub.photo('demo.jpg');
      }, 150);
    } else if (shot === 'edit-photo') {
      setTimeout(function(){ var r = document.querySelector('#order-list [data-order]'); if (r) r.click(); }, 120);
    } else if (shot === 'month') {
      document.querySelector('[data-go="month"]').click();
    } else if (shot === 'expenses') {
      document.querySelector('[data-go="expenses"]').click();
    } else if (shot === 'expense-add') {
      document.querySelector('[data-go="expenses"]').click();
      setTimeout(function(){
        document.getElementById('add-expense').click();
        setTimeout(function(){ press('#x-keypad', ['1','2','0']); }, 90);
      }, 90);
    } else if (shot === 'settings') {
      document.querySelector('[data-go="settings"]').click();
    } else if (shot === 'update') {
      setTimeout(function(){
        window.MandoubUpdate.onCheck({ok:true,newer:true,version:'1.2.6',
          items:['مربع تحديث بيظهر لوحده أول ما تفتح التطبيق لو فيه نسخة أحدث',
                 'زرار تنزيل حقيقي جوه التطبيق بشريط تقدّم وبعدها تثبيت',
                 'إصلاح سطر "فيه نسخة جديدة" بقى تحته زرار تنزيل'],
          apk:'https://github.com/Ismail7-create/Ismail/releases/download/mandoub-v1.2.6/Mandoub-1.2.6.apk'});
      }, 200);
    } else if (shot === 'split' || shot === 'split-end') {
      setTimeout(function () {
        document.getElementById('tab-add').click();
        setTimeout(function () {
          document.getElementById('f-waybill').value = '45231';
          document.getElementById('f-customer').value = 'أحمد سيد';
          press('#keypad', ['1','2','5','0']);
          setTimeout(function () {
            var b = document.querySelector('#pay-seg [data-pay="split"]'); if (b) b.click();
            setTimeout(function () {
              var c = document.getElementById('f-cash');
              c.value = '750';
              c.dispatchEvent(new Event('input', { bubbles: true }));
              setTimeout(function () {
                var body = document.querySelector('#order-sheet .sheet-body');
                if (body) body.scrollTop = (shot === 'split') ? 0 : body.scrollHeight;
              }, 420);
              setTimeout(function () {
                var body = document.querySelector('#order-sheet .sheet-body');
                if (body && shot !== 'split') body.scrollTop = body.scrollHeight;
              }, 1400);
            }, 60);
          }, 80);
        }, 140);
      }, 80);
    } else if (shot === 'splitrow') {
      setTimeout(function () {
        var rows = document.querySelectorAll('#order-list [data-order]');
        for (var i = 0; i < rows.length; i++) {
          if (rows[i].textContent.indexOf('كاش + فوري') >= 0) {
            rows[i].scrollIntoView({ block: 'center' });
            break;
          }
        }
      }, 200);
    } else if (shot === 'yesterday') {
      setTimeout(function () { document.getElementById('prev-day').click(); }, 120);
    } else if (shot === 'backup') {
      document.querySelector('[data-go="settings"]').click();
      setTimeout(function(){ document.getElementById('make-backup').click(); }, 100);
    }
  }
  if (document.readyState === 'complete') setTimeout(run, 60);
  else window.addEventListener('load', function(){ setTimeout(run, 60); });
})();""" % json.dumps(data, ensure_ascii=False)

os.makedirs(OUT, exist_ok=True)
subprocess.run([sys.executable, os.path.join(HERE, "demo_photo.py"),
                os.path.join(OUT, "photos", "demo-page.jpg"),
                os.path.join(OUT, "photos", "demo.jpg")], check=True)
for name in os.listdir(ASSETS):
    src = os.path.join(ASSETS, name)
    dst = os.path.join(OUT, name)
    shutil.copy2(src, dst) if os.path.isfile(src) else shutil.copytree(src, dst, dirs_exist_ok=True)
with open(os.path.join(OUT, "seed.js"), "w", encoding="utf-8") as fh:
    fh.write(SEED)
html_path = os.path.join(OUT, "index.html")
html = open(html_path, encoding="utf-8").read()
html = html.replace('</head>',
                    '<style>*{animation:none !important;transition:none !important}</style>\n</head>')
html = html.replace('<script src="app.js"></script>',
                    '<script src="seed.js"></script>\n<script src="app.js"></script>')
open(html_path, "w", encoding="utf-8").write(html)

today_orders = [o for o in orders if o["date"] == iso(TODAY)]
collected = sum(o["amount"] for o in today_orders if o["delivered"])
print("harness:", OUT)
print("today: %d orders, collected %s, commission %s" % (
    len(today_orders), collected, round(collected * 4 / 1000, 2)))
