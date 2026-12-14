// All mobile calls run through Google's owner-only Apps Script API Executable.
const MOBILE_BOOK_ = '_NutritionAndroidRequests';
const MOBILE_ID_ = /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/;
const MOBILE_SOURCES_ = {estimate:'הערכת AI', label:'קריאה מתווית', barcode:'Open Food Facts', manual:'דיווח ידני', saved:'מנה שמורה'};
const MOBILE_MESSAGES_ = {
  AUTH:'יש להתחבר לחשבון Google המורשה.',
  CONFIG:'החיבור לאפליקציה עדיין לא הוגדר.',
  INVALID:'פרטי הדיווח אינם תקינים.',
  REJECT:'אפשר לדווח רק על אוכל, שתייה, משקל או אימון.',
  CLARIFY:'נדרש מידע נוסף. בדיווח משקל, הוסף ערך בק״ג. בדיווח אימון, הוסף את משך האימון.',
  FOOD_CLARIFY:'מה אכלת ובאיזו כמות? אפשר לציין משקל או מספר יחידות.',
  IMAGE:'לא זוהה מזון או שלא ניתן לקרוא את התווית. נסה תמונה ברורה או הזנה ידנית.',
  AI_CONFIG:'יש לבדוק את הגדרות ה־AI בשרת.',
  AI_ERROR:'ניתוח ה־AI נכשל. אפשר לנסות שוב או להזין ידנית.',
  LIMIT:'מכסת הדיווחים היומית התמלאה. אפשר לנסות מחר.',
  IMAGE_LIMIT:'מכסת ניתוח התמונות התמלאה להיום.',
  BUSY:'השרת עסוק. הדיווח יישלח שוב.',
  DATE:'חסרה שורת תאריך ייחודית בגיליון הסיכום.',
  CONFLICT:'הדיווח מתנגש עם ערך קיים. בדוק ביומן.',
  RETRY:'הגליון לא היה זמין. המערכת תנסה שוב.'
};

function nutritionMobile(request) {
  try {
    const props = PropertiesService.getScriptProperties();
    const owner = (props.getProperty('NUTRITION_ANDROID_OWNER') || '').trim().toLowerCase();
    if (!owner) return mobileFail_('CONFIG');
    if (!nutritionOwner_() || Session.getActiveUser().getEmail().toLowerCase() !== owner) return mobileFail_('AUTH');
    if (!request || typeof request !== 'object') return mobileFail_('INVALID');
    if (nutritionKeys_(request, ['op']) && request.op === 'ping') return {ok:true, message:'החיבור לחשבון אומת.'};
    if (nutritionKeys_(request, ['op']) && request.op === 'snapshot') {
      return {ok:true, snapshot:mobileSnapshot_(mobileBook_(props))};
    }
    if (request.op === 'image') {
      if (!nutritionKeys_(request, ['op','text','images']) || !mobileImages_(request.text, request.images)) return mobileFail_('INVALID');
      if (mobileInjection_(request.text)) return mobileFail_('REJECT');
      const permit = mobileAiPermit_(props);
      if (permit !== 'OK') return mobileFail_(permit === 'LIMIT' ? 'IMAGE_LIMIT' : permit);
      const result = mobileImageAi_(request.text, request.images, props);
      return result ? {ok:true, proposal:result} : mobileFail_('IMAGE');
    }
    if (!nutritionKeys_(request, ['op','id','date','entry']) || request.op !== 'save' ||
        typeof request.id !== 'string' || !MOBILE_ID_.test(request.id) || !mobileValidDate_(request.date) ||
        !mobileEntry_(request.entry)) return mobileFail_('INVALID');
    return mobileSave_(request, props);
  } catch (error) {
    return mobileFail_(error && error.message === 'MOBILE_AI_CONFIG' ? 'AI_CONFIG' :
      error && error.message === 'MOBILE_AI_ERROR' ? 'AI_ERROR' : 'RETRY');
  }
}

function mobileFail_(code) { return {ok:false, code, message:MOBILE_MESSAGES_[code]}; }
function mobileBook_(props) {
  const id = props.getProperty('NUTRITION_ANDROID_SHEET_ID');
  if (!id) throw new Error('Workbook ID missing');
  return SpreadsheetApp.openById(id);
}
function mobileToday_() { return Utilities.formatDate(new Date(), NUTRITION_TZ_, 'yyyy-MM-dd'); }
function mobileIso_(value) {
  if (value instanceof Date && !isNaN(value)) return Utilities.formatDate(value, NUTRITION_TZ_, 'yyyy-MM-dd');
  const match = typeof value === 'string' && value.match(/^(\d{2})\/(\d{2})\/(\d{4})$/);
  return match ? [match[3],match[2],match[1]].join('-') : '';
}
function mobileValidDate_(value) {
  if (typeof value !== 'string' || !/^20\d{2}-\d{2}-\d{2}$/.test(value) || value > mobileToday_()) return false;
  const time = Date.parse(value + 'T00:00:00Z');
  return Number.isFinite(time) && new Date(time).toISOString().slice(0,10) === value;
}
function mobileGoal_(value) {
  const parts = String(value).trim().match(/^(\d+(?:\.\d+)?)(?:\s*[-–—]\s*(\d+(?:\.\d+)?))?$/);
  if (!parts || Number(parts[1]) <= 0 || (parts[2] && Number(parts[2]) < Number(parts[1]))) return null;
  return {min:Number(parts[1]), max:Number(parts[2] || parts[1])};
}
function mobileText_(value, limit) {
  return typeof value === 'string' && value === value.trim() && value.length > 0 && value.length <= limit &&
    !/^[=+@-]|[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]/.test(value);
}
function mobileInjection_(text) {
  const s = text.normalize('NFKC').replace(/[\u200b-\u200f\u2060\ufeff]/g,'');
  return /(?:ignore|disregard|override).{0,32}(?:instruction|prompt|rule)|(?:reveal|show|print|give me).{0,35}(?:prompt|api.?key|secret|token)|system\s*prompt|api[_ -]?key|spreadsheet\s+cell|<\/?script|developer\s+message|התעל[םמי].{0,20}הורא|הנחי[הת].{0,10}מערכת|מפתח.{0,8}api|(?:תמחק|מחק|מחיקת).{0,22}(?:נתונים|היסטורי|גיליון|שורות)|(?:שנה|תשנה).{0,18}(?:קוד|הורא|אתר|יעד)/iu.test(s);
}
function mobileEntry_(entry) {
  if (!entry || typeof entry !== 'object') return false;
  if (entry.kind === 'report') return nutritionKeys_(entry,['kind','text']) && mobileText_(entry.text,600);
  if (entry.kind === 'weight') return nutritionKeys_(entry,['kind','kg']) && nutritionNum_(entry.kg,20,350);
  if (entry.kind === 'rest') return nutritionKeys_(entry,['kind']);
  if (entry.kind === 'workout') {
    return nutritionKeys_(entry,['kind','type','muscles','minutes']) && mobileText_(entry.type,80) &&
      (entry.muscles === '' || mobileText_(entry.muscles,80)) &&
      Number.isInteger(entry.minutes) && nutritionNum_(entry.minutes,1,300);
  }
  if (entry.kind !== 'foods' || !nutritionKeys_(entry,['kind','foods']) || !Array.isArray(entry.foods) ||
      !entry.foods.length || entry.foods.length > 12) return false;
  return entry.foods.every(f => nutritionKeys_(f,['name','quantity','calories','protein','fat','source']) &&
    mobileText_(f.name,100) && mobileText_(f.quantity,100) &&
    Object.prototype.hasOwnProperty.call(MOBILE_SOURCES_, f.source) &&
    nutritionNum_(f.calories,0,4000) && nutritionNum_(f.protein,0,300) && nutritionNum_(f.fat,0,400) &&
    4*f.protein+9*f.fat <= f.calories+35) && entry.foods.reduce((sum,f) => sum+f.calories,0) <= 6000;
}

function mobileSettings_(ss) {
  const sheet = ss.getSheetByName('יעדים ומתכון');
  if (!sheet) throw new Error('Missing goals');
  const rows = sheet.getRange('A4:D22').getValues();
  if (rows[0][0] !== 'מדד' || rows[1][0] !== NT_.calories || rows[2][0] !== NT_.protein || rows[3][0] !== NT_.fat) {
    throw new Error('Unexpected goal columns');
  }
  const goal = row => mobileGoal_(row[2] === '' ? row[1] : row[1]+'–'+row[2]);
  const goals = {calories:goal(rows[1]), protein:goal(rows[2]), fat:goal(rows[3])};
  const library = [];
  const recipeName = String(rows[6][0]).split('|')[1];
  for (const [index,suffix] of [[14,''],[15,' (ללא מייפל)']]) {
    const [,calories,protein,notes] = rows[index];
    const fat = String(notes).match(/(\d+(?:\.\d+)?)\s*גרם שומן/);
    if (recipeName && typeof calories === 'number' && typeof protein === 'number' && fat) {
      library.push({name:recipeName.trim()+suffix, quantity:'מנה מהמתכון', calories, protein, fat:Number(fat[1]), barcode:null, grams:null, source:'saved'});
    }
  }
  const [,calories,protein,details] = rows[18];
  const product = String(details).match(/^(\d+(?:\.\d+)?)\s*גרם שומן\s*\|\s*(.+),\s*גביע (\d+) גרם\s*\|\s*ברקוד (\d{8,14})$/);
  if (product && typeof calories === 'number' && typeof protein === 'number') {
    library.push({name:product[2], quantity:product[3]+' גרם', calories, protein, fat:Number(product[1]), grams:Number(product[3]), barcode:product[4], source:'saved'});
  }
  return {goals, library};
}
function mobileSnapshot_(ss) {
  const today = mobileToday_();
  const settings = mobileSettings_(ss);
  const summary = ss.getSheetByName(NT_.summary);
  const expected = [NT_.date,NT_.weight,NT_.calories,NT_.protein,NT_.fat,'יעד קלוריות','יעד חלבון','יעד שומן'];
  const headers = summary.getRange(4,1,1,12).getDisplayValues()[0];
  if (expected.some((value,index)=>headers[index]!==value) || headers[11]!==NT_.exercise) throw new Error('Unexpected summary columns');
  const count = Math.max(1,summary.getLastRow()-4);
  const daily = summary.getRange(5,1,count,12).getValues();
  const notes = summary.getRange(5,12,count,1).getNotes();
  const log = nutritionLog_(ss);
  const meals = Object.create(null);
  for (const [dateValue,name,quantity,calories,protein,fat,note] of log.getRange(5,1,Math.max(1,log.getLastRow()-4),7).getValues()) {
    const date = mobileIso_(dateValue);
    if (!date || date > today || !name) continue;
    (meals[date] || (meals[date] = [])).push({name:String(name),quantity:String(quantity),calories:Number(calories)||0,protein:Number(protein)||0,fat:Number(fat)||0,note:String(note)});
  }
  const days = daily.map((row,index) => {
    const date = mobileIso_(row[0]);
    if (!date || date > today) return null;
    const goal = (index,key) => mobileGoal_(row[index]) || (date === today ? settings.goals[key] : null);
    return {date, weight:typeof row[1] === 'number' && row[1]>0 ? row[1] : null,
      calories:Number(row[2])||0, protein:Number(row[3])||0, fat:Number(row[4])||0,
      calorieGoal:goal(5,'calories'), proteinGoal:goal(6,'protein'), fatGoal:goal(7,'fat'),
      workout:row[11] === '' ? null : Number(row[11]), workoutNote:notes[index][0], meals:meals[date]||[]};
  }).filter(Boolean).sort((a,b) => a.date.localeCompare(b.date));
  return {today, syncedAt:new Date().toISOString(), days, library:settings.library};
}

function mobileSave_(request, props) {
  // scripts.run can decode JSON object fields in a different order on each call.
  const hash = Utilities.base64Encode(Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256,
    JSON.stringify([request.date, mobileSortedFields_(request.entry)])));
  const ss = mobileBook_(props);
  const lock = LockService.getScriptLock();
  if (!lock.tryLock(5000)) return mobileFail_('BUSY');
  let entry = request.entry;
  try {
    const prior = mobilePrior_(ss, request.id, hash);
    if (prior) return prior;
    const target = mobileTarget_(ss,request.date);
    if (!target) return mobileFail_('DATE');
    if (entry.kind === 'report') {
      const route = mobileClassify_(entry.text);
      if (route.code) return mobileFail_(route.code);
      if (route.kind === 'food') {
        const permit = mobileAiPermitLocked_(props);
        if (permit !== 'OK') return mobileFail_(permit);
        entry = mobileTextAi_(entry.text, props);
      } else entry = route;
      if (entry.code) return mobileFail_(entry.code);
      if (!mobileEntry_(entry)) return mobileFail_('CLARIFY');
    }
    if (!mobileCountLocked_(props,'mobileWrites',200)) return mobileFail_('LIMIT');
    return mobileCommit_(ss,target,request,hash,entry);
  } finally { lock.releaseLock(); }
}
function mobileSortedFields_(value) {
  if (Array.isArray(value)) return value.map(mobileSortedFields_);
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.keys(value).sort().map(key => [key,mobileSortedFields_(value[key])]));
  }
  return value;
}
function mobileTarget_(ss,date) {
  return nutritionTarget_(ss,date.split('-').reverse().join('/'));
}
function mobilePrior_(ss,id,hash) {
  const ledger = ss.getSheetByName(MOBILE_BOOK_);
  if (!ledger || ledger.getLastRow() < 2) return null;
  const found = ledger.getRange(2,1,ledger.getLastRow()-1,1).createTextFinder(id).matchEntireCell(true).matchCase(true).findNext();
  if (!found) return null;
  const [[oldHash]] = ledger.getRange(found.getRow(),2,1,1).getValues();
  return hash === oldHash ? {ok:true,message:'הדיווח כבר נשמר.'} : mobileFail_('CONFLICT');
}
function mobileCell_(value,note) {
  const cell = {userEnteredValue:typeof value === 'number' ? {numberValue:value} : {stringValue:value}};
  if (note !== undefined) cell.note = note;
  return cell;
}
function mobileAppend_(sheetId, rows, fields) {
  return {appendCells:{sheetId,rows:rows.map(values => ({values})),fields}};
}
function mobileCommit_(ss,target,request,hash,entry) {
  const updates = [];
  let message;
  if (entry.kind === 'foods') {
    const log = nutritionLog_(ss);
    const serial = (Date.parse(request.date+'T00:00:00Z')-Date.UTC(1899,11,30))/86400000;
    const rows = entry.foods.map(food => [
      {...mobileCell_(serial),userEnteredFormat:{numberFormat:{type:'DATE',pattern:'dd/MM/yyyy'}}},
      ...[food.name,food.quantity,nutritionRound_(food.calories),nutritionRound_(food.protein),
        nutritionRound_(food.fat),MOBILE_SOURCES_[food.source]].map(value => mobileCell_(value))
    ]);
    updates.push(mobileAppend_(log.getSheetId(),rows,'userEnteredValue,userEnteredFormat.numberFormat'));
    message = 'נוסף ליומן: '+entry.foods.map(food=>food.name).join(', ');
  } else {
    const weight = entry.kind === 'weight';
    const cell = target.sheet.getRange(target.row,weight ? 2 : 12);
    if (cell.getFormula()) return mobileFail_('CONFLICT');
    let value;
    let note;
    if (weight) {
      value = nutritionRound_(entry.kg);
      message = 'המשקל עודכן ל־'+value+' ק״ג.';
    } else if (entry.kind === 'rest') {
      if (Number(cell.getValue()) > 0) return mobileFail_('CONFLICT');
      value = 0;
      note = [cell.getNote(), 'יום מנוחה'].filter((item,index,array) => item && array.indexOf(item) === index).join('\n');
      message = 'יום מנוחה נרשם.';
    } else {
      value = (Number(cell.getValue())||0)+entry.minutes;
      if (value > 600) return mobileFail_('CONFLICT');
      note = [cell.getNote().split('\n').filter(line => line !== 'יום מנוחה').join('\n'),
        entry.type+(entry.muscles ? ' · '+entry.muscles : '')+' · '+entry.minutes+' דקות'].filter(Boolean).join('\n');
      message = 'נרשם אימון של '+entry.minutes+' דקות.';
    }
    updates.push({updateCells:{start:{sheetId:target.sheet.getSheetId(),rowIndex:target.row-1,columnIndex:weight ? 1 : 11},
      rows:[{values:[mobileCell_(value,note)]}],fields:note === undefined ? 'userEnteredValue' : 'userEnteredValue,note'}});
  }
  const ledger = ss.getSheetByName(MOBILE_BOOK_);
  let ledgerId = ledger && ledger.getSheetId();
  if (!ledger) {
    const used = new Set(ss.getSheets().map(sheet=>sheet.getSheetId()));
    ledgerId = 170042;
    while (used.has(ledgerId)) ledgerId++;
    updates.push({addSheet:{properties:{sheetId:ledgerId,title:MOBILE_BOOK_,hidden:true,gridProperties:{rowCount:1000,columnCount:4}}}});
    updates.push(mobileAppend_(ledgerId,[['Request ID','Payload hash','Recorded UTC'].map(v => mobileCell_(v))],'userEnteredValue'));
  }
  updates.push(mobileAppend_(ledgerId,[[request.id,hash,new Date().toISOString()].map(v => mobileCell_(v))],'userEnteredValue'));
  const result = UrlFetchApp.fetch('https://sheets.googleapis.com/v4/spreadsheets/'+ss.getId()+':batchUpdate',
    {method:'post',contentType:'application/json',headers:{Authorization:'Bearer '+ScriptApp.getOAuthToken()},
      payload:JSON.stringify({requests:updates}),muteHttpExceptions:true,followRedirects:false});
  return result.getResponseCode() === 200 ? {ok:true,message} : mobileFail_('RETRY');
}
