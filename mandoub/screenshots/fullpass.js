(function(){
  var out=[], errs=[], pass=0, fail=0;
  window.addEventListener('error', function(e){ errs.push(String(e.message)); });
  window.addEventListener('unhandledrejection', function(e){ errs.push('rej:'+String(e.reason)); });
  function $(id){ return document.getElementById(id); }
  function ok(name, cond, detail){ if(cond){pass++; out.push('  PASS '+name+(detail?' = '+detail:''));} else {fail++; out.push('  FAIL '+name+(detail?' = '+detail:''));} }
  function tap(id){ var el=$(id); if(!el){ out.push('  MISSING #'+id); fail++; return false; } el.click(); return true; }
  function setVal(id,v){ var el=$(id); if(!el){ out.push('  MISSING #'+id); fail++; return false; } el.value=v; el.dispatchEvent(new Event('input',{bubbles:true})); el.dispatchEvent(new Event('change',{bubbles:true})); return true; }
  function press(sel,keys){ keys.forEach(function(k){ var b=document.querySelector(sel+' [data-k="'+k+'"]'); if(b) b.click(); else { out.push('  MISSING key '+k); fail++; } }); }
  function vis(id){ return $(id) && $(id).hidden === false; }
  var steps=[];
  function step(fn){ steps.push(fn); }
  function run(i){
    if(i>=steps.length){ finish(); return; }
    try { steps[i](); } catch(e){ fail++; out.push('  EXCEPTION in step '+i+': '+e.message); }
    setTimeout(function(){ run(i+1); }, 160);
  }
  function finish(){
    out.push('errors: '+JSON.stringify(errs));
    out.push('PASS '+pass+'  FAIL '+fail);
    var pre=document.createElement('pre'); pre.id='t-out'; pre.textContent=out.join('\n');
    document.body.appendChild(pre);
  }

  step(function(){ out.push('== splash =='); tap('splash'); ok('splash hides on tap', $('splash').classList.contains('hide')); });
  step(function(){ out.push('== tabs ==');
    ['home','month','expenses','settings'].forEach(function(t){
      document.querySelector('[data-go="'+t+'"]').click();
      ok('tab '+t, $('view-'+t).classList.contains('is-active'));
    });
    document.querySelector('[data-go="home"]').click();
  });
  var o0, e0, st;
  step(function(){ out.push('== add order (the «أوردر» button) =='); st=window.Mandoub.state(); o0=st.orders.length; e0=st.expenses.length;
    tap('tab-add'); ok('sheet opens', vis('order-sheet'));
    setVal('f-waybill','900111'); setVal('f-customer','عميل تجريبي');
    setVal('f-phone','01000000001'); setVal('f-phone2','01000000002');
    setVal('f-qty','2'); setVal('f-area','مدينة نصر');
    setVal('f-address','شارع عباس العقاد برج 12 الدور 3');
    setVal('f-deliveredBy','حسين حسن');
    press('#keypad',['1','0','0','0']);
    tap('order-save');
  });
  step(function(){ st=window.Mandoub.state(); ok('order saved', st.orders.length===o0+1);
    var o=st.orders[st.orders.length-1];
    ok('fields saved', o.waybill==='900111'&&o.customer==='عميل تجريبي'&&o.phone==='01000000001'&&o.phone2==='01000000002'&&o.qty==='2'&&Number(o.amount)===1000, o.waybill+'|'+o.customer+'|'+o.phone+'|'+o.phone2+'|'+o.qty+'|'+o.amount);
    ok('sheet closed', $('order-sheet').hidden===true);
    var collected=Number(String($('h-collected').textContent).replace(/,/g,''));
    ok('commission = collected*rate/1000', Number(String($('h-comm').textContent).replace(/,/g,''))===Math.round(collected*st.rate/10)/100, $('h-comm').textContent+' on '+collected);
  });
  step(function(){ out.push('== edit =='); document.querySelector('#order-list [data-order]').click();
    ok('edit opens', vis('order-sheet')); ok('edit title', $('order-title').textContent.indexOf('تعديل')>=0, $('order-title').textContent);
    setVal('f-customer','عميل تجريبي معدل'); tap('order-save');
  });
  step(function(){ var s2=window.Mandoub.state(); ok('edit did not duplicate', s2.orders.length===o0+1);
    var e=s2.orders.filter(function(x){return x.waybill==='900111';})[0];
    ok('edit saved', e && e.customer==='عميل تجريبي معدل', e&&e.customer);
    document.querySelector('#order-list [data-order]').click(); tap('order-delete'); ok('confirm opens', vis('confirm-sheet'));
    tap('confirm-yes');
  });
  step(function(){ ok('order deleted', window.Mandoub.state().orders.length===o0, String(window.Mandoub.state().orders.length)); });
  step(function(){ out.push('== expense =='); document.querySelector('[data-go="expenses"]').click(); tap('add-expense');
    ok('expense sheet', vis('expense-sheet')); press('#x-keypad',['5','0']); tap('exp-save');
  });
  step(function(){ ok('expense saved', window.Mandoub.state().expenses.length===e0+1); });
  step(function(){ out.push('== rate + commission =='); document.querySelector('[data-go="settings"]').click();
    setVal('rate-input','10'); tap('save-rate');
  });
  step(function(){ ok('rate saved', window.Mandoub.state().rate===10, String(window.Mandoub.state().rate));
    document.querySelector('[data-go="home"]').click();
    var c=Number(String($('h-collected').textContent).replace(/,/g,''));
    ok('commission follows new rate', Number(String($('h-comm').textContent).replace(/,/g,''))===Math.round(c*10/10)/100, $('h-comm').textContent);
    document.querySelector('[data-go="settings"]').click(); setVal('rate-input','4'); tap('save-rate');
  });
  step(function(){ out.push('== sheets =='); tap('whatsnew-open'); ok('whatsnew', vis('wn-sheet')); tap('wn-ok');
    tap('privacy-open'); ok('privacy', vis('privacy-sheet')); tap('privacy-ok');
    tap('license-open'); ok('license', vis('license-sheet')); tap('license-ok');
    tap('restore-open'); ok('restore', vis('restore-sheet')); tap('make-backup');
    ok('backup code made', ($('backup-box').value||'').indexOf('MNDB1.')===0, ($('backup-box').value||'').slice(0,12));
    tap('restore-close');
  });
  step(function(){ out.push('== reading screen -> form =='); document.querySelector('[data-go="home"]').click(); tap('tab-add');
    setVal('ocr-waybill','100316112146'); setVal('ocr-amount','5005.05'); setVal('ocr-qty','1');
    setVal('ocr-customer','غاده رجب محمود محمد'); setVal('ocr-area','المقطم');
    setVal('ocr-address','المقطم الهضبه الوسطى الحي الثاني');
    setVal('ocr-phone','01130522683'); setVal('ocr-phone2','01000000009');
    ok('no رقم الشحنة on reading screen', !$('ocr-shipment'));
    ok('no ملاحظات البوليصة on reading screen', !$('ocr-notes'));
    ok('no ملاحظات البوليصة in form', !$('f-bnotes'));
    ok('no رقم الشحنة in form', !$('f-shipment'));
    tap('ocr-use');
  });
  step(function(){ ok('form got waybill', $('f-waybill').value==='100316112146', $('f-waybill').value);
    ok('form got phone2', $('f-phone2').value==='01000000009', $('f-phone2').value);
    ok('form got address', $('f-address').value.indexOf('المقطم')===0, $('f-address').value);
    tap('order-close');
  });
  step(function(){ out.push('== photo -> OCR -> sheet (the real path) ==');
    document.querySelector('[data-go="home"]').click(); tap('tab-add');
    setVal('f-waybill',''); setVal('f-customer','');
    window.Mandoub.photo('demo.jpg'); tap('photo-read');
  });
  step(function(){ ok('reading sheet opened', vis('ocr-sheet'));
    ok('ocr phone2', $('ocr-phone2').value==='01130522683', $('ocr-phone2').value);
    ok('ocr waybill', $('ocr-waybill').value==='100316112146', $('ocr-waybill').value);
    ok('ocr customer', $('ocr-customer').value==='غاده رجب محمود محمد', $('ocr-customer').value);
    ok('ocr address', ($('ocr-address').value||'').indexOf('المقطم')===0, $('ocr-address').value);
    tap('ocr-use');
  });
  step(function(){ ok('form filled from photo: waybill', $('f-waybill').value==='100316112146', $('f-waybill').value);
    ok('form filled from photo: phone2', $('f-phone2').value==='01130522683', $('f-phone2').value);
    tap('order-close');
  });

  step(function(){ out.push('== first-run intro ==');
    ok('intro shows on first run', vis('intro'));
    tap('intro-next'); tap('intro-next'); tap('intro-next');
    ok('intro closes after 3 steps', $('intro').hidden === true);
    ok('intro flag saved', localStorage.getItem('mandoub.intro') === '1');
  });
  step(function(){ out.push('== app lock ==');
    document.querySelector('[data-go="settings"]').click();
    tap('lock-open'); ok('lock setup opens', vis('lock-screen'));
    setVal('lock-input','12'); tap('lock-go');
    ok('short pin refused', window.Mandoub.lockState().on === false, $('lock-hint').textContent);
    setVal('lock-input','1234'); tap('lock-go');
    ok('lock on', window.Mandoub.lockState().on === true);
    ok('lock screen closed after set', $('lock-screen').hidden === true);
  });
  step(function(){ window.Mandoub.lockNow(); ok('lock asks on open', vis('lock-screen'));
    setVal('lock-input','9999'); tap('lock-go');
    ok('wrong pin refused', $('lock-screen').hidden === false, $('lock-hint').textContent);
    setVal('lock-input','1234'); tap('lock-go');
    ok('right pin opens', $('lock-screen').hidden === true);
  });
  step(function(){ window.Mandoub.lockNow(); tap('lock-fp'); });
  step(function(){ ok('fingerprint opens', $('lock-screen').hidden === true); });
  step(function(){ out.push('== export ==');
    document.querySelector('[data-go="settings"]').click();
    tap('export-orders');
    ok('csv made', !!window.__exported && /\.csv$/.test(window.__exported.name), window.__exported && window.__exported.name);
    ok('csv has header', window.Mandoub.csv().indexOf('بوليصة الشحن') > 0);
    ok('csv rows = orders + header', window.Mandoub.csv().trim().split('\r\n').length === window.Mandoub.state().orders.length + 1);
  });
  step(function(){ out.push('== automatic backup ==');
    tap('backup-now');
    ok('backup written', !!window.__backedUp && /\.csv$/.test(window.__backedUp.name), window.__backedUp && window.__backedUp.name);
    ok('last backup recorded', Number(localStorage.getItem('mandoub.lastBackup') || 0) > 0);
    ok('settings shows the date', $('auto-backup-line').textContent !== 'لسه ماعملتش', $('auto-backup-line').textContent);
  });
  step(function(){ out.push('== privacy: one entry, link inside ==');
    ok('only one privacy button', document.querySelectorAll('#privacy-open').length === 1 && !document.getElementById('privacy-link'));
    tap('privacy-open'); ok('privacy sheet opens', vis('privacy-sheet'));
    tap('privacy-web');
    ok('public privacy page opened from inside', String(window.__openedLink || '').indexOf('privacy.html') > 0, window.__openedLink);
    tap('privacy-ok');
  });
  step(function(){ out.push('== update download shape ==');
    document.querySelector('[data-go="settings"]').click();
    tap('check-update');
  });
  step(function(){ var c = $('upd-cancel'); if (c) c.click(); });
  step(function(){
    ok('update button offers the new version', $('update-download').textContent.indexOf('9.9.9') > 0, $('update-download').textContent);
    tap('update-download');
  });
  step(function(){
    ok('under the bar only the percentage', $('update-hint').textContent.trim() === '42%', $('update-hint').textContent);
    var b = $('update-download');
    ok('button says it is downloading', b.textContent.indexOf('جاري تنزيل التحديث') >= 0, b.textContent);
    ok('no percentage inside the button', b.textContent.indexOf('%') < 0, b.textContent);
    ok('button is plain text', b.querySelectorAll('span').length === 0, String(b.querySelectorAll('span').length));
    ok('bar filled to 42', $('update-bar-fill').style.width === '42%', $('update-bar-fill').style.width);
  });
  step(function(){ out.push('== the two quick picks for «اسم اللي سلّم» ==');
    document.querySelector('[data-go="home"]').click(); tap('tab-add');
    ok('picks hidden until the field is tapped', $('deliver-picks').hidden === true);
    tap('f-deliveredBy');
  });
  step(function(){
    ok('two choices appear', $('deliver-picks').hidden === false);
    ok('one is المندوب', $('deliver-rep').textContent.indexOf('المندوب') === 0, $('deliver-rep').textContent);
    ok('one is السواق', $('deliver-driver').textContent.indexOf('السواق') === 0, $('deliver-driver').textContent);
    tap('deliver-rep');
  });
  step(function(){
    ok('picking fills the field', $('f-deliveredBy').value.length > 0, $('f-deliveredBy').value);
    ok('picks close after picking', $('deliver-picks').hidden === true);
    setVal('f-deliveredBy', 'اسم مكتوب');
    ok('typing still works', $('f-deliveredBy').value === 'اسم مكتوب', $('f-deliveredBy').value);
    tap('order-close');
  });
  step(function(){ out.push('== an unsure number is marked, not blanked ==');
    tap('tab-add');
    window.Mandoub.photo('demo.jpg'); tap('photo-read');
  });
  step(function(){
    ok('the unsure value is still filled', $('ocr-amount').value === '5005.05', $('ocr-amount').value);
    ok('and it is marked', $('ocr-amount').classList.contains('unsure'));
    ok('a sure value is not marked', !$('ocr-waybill').classList.contains('unsure'));
    tap('ocr-close'); tap('order-close');
  });
  step(function(){ out.push('== the order card and its header line ==');
    document.querySelector('[data-go="home"]').click();
    ok('one undelivered reads singular', $('h-pending').textContent === '1 لسه متسلّمش', $('h-pending').textContent);
    var row = document.querySelector('#order-list [data-order]');
    ok('card has a left side block', !!row.querySelector('.row-side'));
    var side = row.querySelector('.row-side');
    ok('badges sit in it', !!side.querySelector('.row-badges'));
    ok('the amount sits under them', !!side.querySelector('.row-amount'));
    ok('the waybill is not next to the badges', !row.querySelector('.row-top .badge'), String(row.querySelectorAll('.row-top .badge').length));
    ok('no رقم الليدر in the form', !document.getElementById('f-leader'));
  });
  step(function(){ out.push('== the mobile is exactly 11 digits ==');
    document.querySelector('[data-go="home"]').click();
    var before = window.Mandoub.state().orders.length;
    tap('tab-add');
    setVal('f-waybill', '900222'); setVal('f-customer', 'عميل فون');
    setVal('f-phone', '0100751089');          // ten digits
    press('#keypad', ['1', '0', '0']);
    tap('order-save');
    ok('a ten-digit number does not save', window.Mandoub.state().orders.length === before,
      String(window.Mandoub.state().orders.length));
    setVal('f-phone', '02007510897');         // eleven digits, wrong start
    tap('order-save');
    ok('a number not starting 01 does not save', window.Mandoub.state().orders.length === before,
      String(window.Mandoub.state().orders.length));
    setVal('f-phone', '01007510897');
    setVal('f-phone2', '0100751089777');      // too long, the box trims it
    ok('the box trims to 11', $('f-phone2').value.length === 11, $('f-phone2').value);
    setVal('f-phone', '01007510897');
    tap('order-save');
    ok('a proper number saves', window.Mandoub.state().orders.length === before + 1,
      String(window.Mandoub.state().orders.length));
  });
  step(function(){ out.push('== the screen survives leaving the app ==');
    document.querySelector('[data-go="home"]').click();
    tap('tab-add');
    setVal('f-customer', 'عميل نصف مدخل');
    setVal('f-phone', '01007510899');
    press('#keypad', ['8', '8']);
    window.Mandoub.save();
    var raw = localStorage.getItem('mandoub.session');
    ok('a session was stored', !!raw, raw ? raw.length + ' chars' : 'null');
    var s = null; try { s = JSON.parse(raw); } catch (e) {}
    ok('it remembers the open sheet', !!(s && s.sheet && s.sheet.draft));
    ok('and the half-typed customer', !!(s && s.sheet && s.sheet.draft && s.sheet.draft.customer === 'عميل نصف مدخل'),
      s && s.sheet && s.sheet.draft ? s.sheet.draft.customer : '');
    ok('and the amount on the pad', !!(s && s.sheet && String(s.sheet.amount) === '88'),
      s && s.sheet ? String(s.sheet.amount) : '');
    // the app was killed and rebuilt: the page starts empty, the session is
    // the only thing left, and the boot path restores it.
    $('order-sheet').hidden = true;
    $('f-customer').value = ''; $('f-phone').value = ''; $('f-amount').textContent = '0';
    localStorage.setItem('mandoub.session', raw);
    window.Mandoub.restore();
    ok('the same screen comes back', vis('order-sheet'));
    ok('with the half-typed customer', $('f-customer').value === 'عميل نصف مدخل', $('f-customer').value);
    ok('and the amount on the pad', $('f-amount').textContent.indexOf('88') >= 0, $('f-amount').textContent);
    tap('order-close');
    ok('the draft is not saved as an order', window.Mandoub.state().orders.length === 111,
      String(window.Mandoub.state().orders.length));
  });
  step(function(){ out.push('== a number that fails its rule is red and holds the save ==');
    window.__ocrOverride = {ok:true, found:true, layout:'columns', rows:13,
      fields:{waybill:'16112107', amount:'1512.90', cartons:'7',
        name:'كريم مدوح عبدالمحسن', area:'المقطم', address:'المقطم شارع 9 قطعه 7967',
        phone:'01224669677', phone2:'01224669677', unsure:[], bad:['waybill','cartons']},
      conf:{}, waybill:'16112107', amount:'1512.90', name:'كريم مدوح', phone:'01224669677'};
    document.querySelector('[data-go="home"]').click(); tap('tab-add');
    window.Mandoub.photo('demo.jpg'); tap('photo-read');
  });
  step(function(){
    ok('the bad waybill is marked red', $('ocr-waybill').classList.contains('bad'));
    ok('the bad count is marked red', $('ocr-qty').classList.contains('bad'));
    ok('the good amount is not red', !$('ocr-amount').classList.contains('bad'));
    tap('ocr-use');
    ok('the save is held while a cell is red', vis('ocr-sheet'));
    setVal('ocr-waybill', '100316112107');
    setVal('ocr-qty', '1');
    ok('fixing the cell clears the red', !$('ocr-waybill').classList.contains('bad'));
    tap('ocr-use');
    ok('now the values go through', !vis('ocr-sheet'));
    ok('and the fixed waybill is the one used', $('f-waybill').value === '100316112107', $('f-waybill').value);
    tap('order-close');
    window.__ocrOverride = null;
  });
  step(function(){ out.push('== the word is «نقدي» ==');
    ok('the payment button reads نقدي', document.querySelector('[data-pay="cash"]').textContent.trim() === 'نقدي',
      document.querySelector('[data-pay="cash"]').textContent);
    ok('the header chip reads نقدي', $('h-cash').parentNode.textContent.indexOf('نقدي') === 0,
      $('h-cash').parentNode.textContent.trim());
    ok('the order card badge reads نقدي', document.querySelector('#order-list .badge.cash').textContent.trim() === 'نقدي',
      document.querySelector('#order-list .badge.cash').textContent);
    ok('the csv column reads نقدي', window.Mandoub.csv().split('\r\n')[0].indexOf('نقدي') > 0);
  });
  step(function(){ out.push('== the phone comes from the phone column only ==');
    var st = window.Mandoub.state();
    ok('no order carries a phone from the address', st.orders.every(function(o){ return !o.phone || /^01\d{9}$/.test(o.phone); }));
  });
  step(function(){ out.push('== navigation =='); tap('prev-day'); tap('next-day'); tap('prev-month'); tap('next-month'); tap('check-update');
    ok('still alive after nav + update check', !!window.Mandoub);
  });
  setTimeout(function(){ run(0); }, 1300);
})();
