/* KhataBill Desktop — Compatible with KhataBill Android JSON Backup (khatabill_backup_v1) */

const INDIAN_STATES = [
  'Rajasthan', 'Andhra Pradesh', 'Assam', 'Bihar', 'Chhattisgarh', 'Delhi', 'Goa', 'Gujarat',
  'Haryana', 'Himachal Pradesh', 'Jammu and Kashmir', 'Jharkhand', 'Karnataka', 'Kerala',
  'Madhya Pradesh', 'Maharashtra', 'Odisha', 'Punjab', 'Tamil Nadu', 'Telangana',
  'Uttar Pradesh', 'Uttarakhand', 'West Bengal'
];

const EXPENSE_CATEGORIES = ['RENT', 'ELECTRICITY', 'SALARY', 'TRANSPORT', 'PACKAGING', 'MAINTENANCE', 'OTHER'];

const DEFAULT_STATE = () => ({
  format: 'khatabill_backup_v1',
  latestInvoiceCounter: 1001,
  businessSettings: {
    companyName: 'My Business',
    address: '',
    city: '',
    state: 'Rajasthan',
    email: '',
    gstin: '',
    mobile: '',
    bankName: '',
    accountNo: '',
    ifscCode: '',
    panNo: '',
    invoicePrefix: '',
    nextInvoiceNumber: 1001
  },
  parties: [],
  inventory: [],
  invoices: [],
  expenses: [],
  partyPayments: [],
  security: {
    pinEnabled: false,
    pinHash: '',
    failedAttempts: 0,
    lockoutUntil: 0
  }
});

let appState = DEFAULT_STATE();
let currentTab = 'dashboard';
let reportMonthFilter = currentYearMonth();
let draftLineItems = [{ description: '', hsnSac: '', quantity: 1, unit: 'PCS', rate: 0, gstRate: 18 }];

const hasElectron = typeof window !== 'undefined' && !!window.khatabillDesktop;

function esc(str) {
  return String(str == null ? '' : str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function xmlEsc(str) {
  return String(str == null ? '' : str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;');
}

function safeCsvCell(raw) {
  let clean = String(raw == null ? '' : raw).replace(/\r\n|\n|\r|\0/g, ' ');
  const trimmed = clean.trimStart();
  if (trimmed && ['=', '+', '-', '@'].includes(trimmed[0]) && !/^[+-]?\d+(\.\d+)?%?$/.test(trimmed)) {
    clean = "'" + clean;
  } else if (clean.startsWith('\t')) {
    clean = "'" + clean;
  }
  if (clean.includes(',') || clean.includes('"') || clean.startsWith(' ') || clean.endsWith(' ')) {
    return '"' + clean.replace(/"/g, '""') + '"';
  }
  return clean;
}

function round2(n) {
  const num = Number(n);
  if (!Number.isFinite(num)) return 0;
  return Math.round(num * 100) / 100;
}

function fmtInr(n) {
  const val = round2(n);
  return '₹' + val.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function todayDisplay() {
  const d = new Date();
  const dd = String(d.getDate()).padStart(2, '0');
  const mm = String(d.getMonth() + 1).padStart(2, '0');
  return `${dd}/${mm}/${d.getFullYear()}`;
}

function currentYearMonth() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
}

function parseDateToYm(rawDate) {
  if (!rawDate) return '';
  const s = String(rawDate).trim();
  const dmy = s.match(/^(\d{1,2})[\/\-](\d{1,2})[\/\-](\d{2,4})$/);
  if (dmy) {
    const yr = dmy[3].length === 2 ? '20' + dmy[3] : dmy[3];
    return `${yr}-${dmy[2].padStart(2, '0')}`;
  }
  const ymd = s.match(/^(\d{4})[\/\-](\d{1,2})[\/\-](\d{1,2})$/);
  if (ymd) {
    return `${ymd[1]}-${ymd[2].padStart(2, '0')}`;
  }
  return '';
}

function toTallyDate(rawDate) {
  const s = String(rawDate || '').trim();
  const dmy = s.match(/^(\d{1,2})[\/\-](\d{1,2})[\/\-](\d{2,4})$/);
  if (dmy) {
    const yr = dmy[3].length === 2 ? '20' + dmy[3] : dmy[3];
    return `${yr}${dmy[2].padStart(2, '0')}${dmy[1].padStart(2, '0')}`;
  }
  const ymd = s.match(/^(\d{4})[\/\-](\d{1,2})[\/\-](\d{1,2})$/);
  if (ymd) return `${ymd[1]}${ymd[2].padStart(2, '0')}${ymd[3].padStart(2, '0')}`;
  const d = new Date();
  return `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}`;
}

function uid() {
  return 'kb_' + Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 8);
}

function showToast(msg) {
  const el = document.getElementById('toast');
  if (!el) return;
  el.textContent = msg;
  el.style.display = 'block';
  clearTimeout(showToast._t);
  showToast._t = setTimeout(() => { el.style.display = 'none'; }, 3200);
}

/* ---------- PBKDF2-HMAC-SHA256 PIN Security ---------- */

async function hashPinPbkdf2(pin) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const keyMat = await crypto.subtle.importKey('raw', new TextEncoder().encode(pin), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', salt, iterations: 100000, hash: 'SHA-256' }, keyMat, 256);
  const toHex = (arr) => Array.from(new Uint8Array(arr)).map((b) => b.toString(16).padStart(2, '0')).join('');
  return `KBPIN1:${toHex(salt)}:${toHex(bits)}`;
}

async function verifyPinPbkdf2(pin, stored) {
  if (!stored || !stored.startsWith('KBPIN1:')) return false;
  const parts = stored.slice(7).split(':');
  if (parts.length !== 2) return false;
  const fromHex = (hex) => new Uint8Array(hex.match(/.{1,2}/g).map((b) => parseInt(b, 16)));
  const salt = fromHex(parts[0]);
  const expected = fromHex(parts[1]);
  const keyMat = await crypto.subtle.importKey('raw', new TextEncoder().encode(pin), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', salt, iterations: 100000, hash: 'SHA-256' }, keyMat, 256);
  const actual = new Uint8Array(bits);
  if (actual.length !== expected.length) return false;
  let diff = 0;
  for (let i = 0; i < actual.length; i++) diff |= (actual[i] ^ expected[i]);
  return diff === 0;
}

/* ---------- Persistence (Electron File Store + LocalStorage fallback) ---------- */

async function loadState() {
  let loaded = null;
  if (hasElectron) {
    loaded = await window.khatabillDesktop.loadStore();
  } else {
    try {
      loaded = JSON.parse(localStorage.getItem('khatabill_desktop_store') || 'null');
    } catch { loaded = null; }
  }
  if (loaded && typeof loaded === 'object') {
    mergeBackupIntoState(loaded, true);
  }
  updateFirmHeader();
}

async function persistState() {
  updateFirmHeader();
  if (hasElectron) {
    await window.khatabillDesktop.saveStore(appState);
  } else {
    localStorage.setItem('khatabill_desktop_store', JSON.stringify(appState));
  }
}

function parseInvoiceNumberParts(raw) {
  const trimmed = String(raw || '').trim();
  const match = trimmed.match(/^(.*?)(\d+)$/);
  if (!match) return null;
  const num = parseInt(match[2], 10);
  if (!Number.isFinite(num)) return null;
  return { prefix: match[1], number: num, digitWidth: match[2].length };
}

function formatSeqInvoiceNumber(prefix, num, digitWidth) {
  const digits = digitWidth > 1 ? String(num).padStart(digitWidth, '0') : String(num);
  return `${prefix}${digits}`;
}

function sortInvoicesDesc(list) {
  return [...list].sort((a, b) => {
    const pa = parseInvoiceNumberParts(a.invoiceNumber);
    const pb = parseInvoiceNumberParts(b.invoiceNumber);
    const na = pa ? pa.number : Number.MIN_SAFE_INTEGER;
    const nb = pb ? pb.number : Number.MIN_SAFE_INTEGER;
    if (nb !== na) return nb - na;
    const da = parseDateToYm(a.invoiceDate) || '';
    const db = parseDateToYm(b.invoiceDate) || '';
    if (db !== da) return db.localeCompare(da);
    return String(b.invoiceNumber || '').localeCompare(String(a.invoiceNumber || ''));
  });
}

function findMissingSaleInvoiceNumbers(invoices, maxResults = 10) {
  const sales = invoices.filter((i) => (i.billType || 'SALE').toUpperCase() === 'SALE');
  const parsed = sales.map((i) => parseInvoiceNumberParts(i.invoiceNumber)).filter(Boolean);
  if (parsed.length < 2) return [];
  const best = parsed.reduce((acc, cur) => (cur.number > acc.number ? cur : acc), parsed[0]);
  const minNum = parsed.reduce((m, cur) => Math.min(m, cur.number), parsed[0].number);
  const maxNum = best.number;
  if (maxNum <= minNum + 1) return [];
  const existing = new Set(parsed.map((p) => p.number));
  const start = Math.max(minNum, maxNum - 500);
  const missing = [];
  for (let n = start; n < maxNum && missing.length < maxResults; n++) {
    if (!existing.has(n)) {
      missing.push(formatSeqInvoiceNumber(best.prefix, n, best.digitWidth));
    }
  }
  return missing;
}

function suggestNextDesktopInvoiceNumber(billType = 'SALE') {
  const b = appState.businessSettings;
  const sameType = appState.invoices.filter((i) => (i.billType || 'SALE').toUpperCase() === billType);
  const parsed = sameType.map((i) => parseInvoiceNumberParts(i.invoiceNumber)).filter(Boolean);
  const best = parsed.length ? parsed.reduce((a, c) => (c.number > a.number ? c : a), parsed[0]) : null;
  if (billType === 'SALE' && best) {
    const missing = findMissingSaleInvoiceNumbers(appState.invoices, 1);
    if (missing.length > 0) return missing[0];
    return formatSeqInvoiceNumber(best.prefix, best.number + 1, best.digitWidth);
  }
  if (best) {
    return formatSeqInvoiceNumber(best.prefix, best.number + 1, best.digitWidth);
  }
  if (billType === 'PURCHASE') {
    return `${b.invoicePrefix || 'PUR-'}1`;
  }
  return `${b.invoicePrefix || ''}${Math.max(1, Number(b.nextInvoiceNumber) || 1001)}`;
}

function validateDesktopInvoiceNumber(candidate, billType = 'SALE') {
  const trimmed = String(candidate || '').trim();
  const missing = billType === 'SALE' ? findMissingSaleInvoiceNumbers(appState.invoices, 8) : [];
  const sameType = appState.invoices.filter((i) => (i.billType || 'SALE').toUpperCase() === billType);
  const parsedList = sameType.map((i) => parseInvoiceNumberParts(i.invoiceNumber)).filter(Boolean);
  const highest = parsedList.length ? parsedList.reduce((a, c) => (c.number > a.number ? c : a), parsedList[0]) : null;
  const highestFormatted = highest ? formatSeqInvoiceNumber(highest.prefix, highest.number, highest.digitWidth) : null;
  const nextSequential = highest
    ? formatSeqInvoiceNumber(highest.prefix, highest.number + 1, highest.digitWidth)
    : suggestNextDesktopInvoiceNumber(billType);

  if (!trimmed) {
    return { valid: false, error: 'Enter an Invoice Number.', nextSequential, missing };
  }
  if (appState.invoices.some((i) => String(i.invoiceNumber || '').trim().toLowerCase() === trimmed.toLowerCase())) {
    return { valid: false, error: `Invoice #${trimmed} already exists. Use a unique number.`, nextSequential, missing };
  }
  if (billType === 'SALE' && highest) {
    const cand = parseInvoiceNumberParts(trimmed);
    if (!cand || cand.number <= 0) {
      return { valid: false, error: `Valid numeric invoice number dalein (e.g. #${nextSequential}).`, nextSequential, missing };
    }
    if (cand.number > highest.number + 1) {
      const gapHint = missing.length ? ` ya chhoota hua #${missing[0]}` : '';
      return {
        valid: false,
        error: `Invoice number skip nahi kar sakte! Sabse bada bill #${highestFormatted} hai — agla valid number #${nextSequential}${gapHint} hi dal sakte hain.`,
        nextSequential,
        missing
      };
    }
  }
  return { valid: true, error: null, nextSequential, missing };
}

function mergeBackupIntoState(raw, replaceAll = false) {
  const base = replaceAll ? DEFAULT_STATE() : appState;
  const profile = raw.businessSettings || raw.businessProfile || raw.settings || null;
  if (profile) {
    base.businessSettings = { ...base.businessSettings, ...profile };
  }
  if (Array.isArray(raw.parties)) base.parties = raw.parties;
  if (Array.isArray(raw.inventory)) base.inventory = raw.inventory;
  if (Array.isArray(raw.invoices)) {
    const seenNos = new Set();
    const deduped = [];
    for (const inv of raw.invoices) {
      const key = String(inv?.invoiceNumber || '').trim().toLowerCase();
      if (key && seenNos.has(key)) continue;
      if (key) seenNos.add(key);
      deduped.push(inv);
    }
    base.invoices = sortInvoicesDesc(deduped);
  }
  if (Array.isArray(raw.expenses)) base.expenses = raw.expenses;
  if (Array.isArray(raw.partyPayments)) base.partyPayments = raw.partyPayments;
  if (raw.security && typeof raw.security === 'object') {
    base.security = { ...base.security, ...raw.security };
  }
  const saleParsed = base.invoices
    .filter((i) => (i.billType || 'SALE').toUpperCase() === 'SALE')
    .map((i) => parseInvoiceNumberParts(i.invoiceNumber))
    .filter(Boolean);
  const highestInv = saleParsed.reduce((max, p) => Math.max(max, p.number), 0);
  base.latestInvoiceCounter = highestInv > 0
    ? highestInv + 1
    : Math.max(Number(raw.latestInvoiceCounter) || 1001, Number(base.businessSettings.nextInvoiceNumber) || 1001);
  base.businessSettings.nextInvoiceNumber = base.latestInvoiceCounter;
  appState = base;
}

function updateFirmHeader() {
  const el = document.getElementById('sidebarFirmName');
  if (el) el.textContent = appState.businessSettings.companyName || 'KhataBill Desktop';
}

/* ---------- Report & P&L Analytics Engine ---------- */

function computeMonthlyReport(ym) {
  const isAll = ym === 'ALL';
  const periodInvoices = appState.invoices.filter((inv) => isAll || parseDateToYm(inv.invoiceDate) === ym);
  const periodExpenses = appState.expenses.filter((exp) => isAll || parseDateToYm(exp.date) === ym);
  const sales = periodInvoices.filter((i) => (i.billType || 'SALE').toUpperCase() === 'SALE');
  const purchases = periodInvoices.filter((i) => (i.billType || '').toUpperCase() === 'PURCHASE');

  const invCostMap = new Map();
  appState.inventory.forEach((it) => {
    if (it.name) invCostMap.set(it.name.trim().toLowerCase(), Number(it.purchaseRate) || 0);
  });

  let totalRevenue = 0;
  let grossSalesWithTax = 0;
  let outputGst = 0;
  let outputCgst = 0;
  let outputSgst = 0;
  let outputIgst = 0;
  let cogs = 0;
  let cash = 0, upi = 0, card = 0, bank = 0, creditPending = 0;

  sales.forEach((inv) => {
    const taxable = Number(inv.taxableValue) || 0;
    const grand = Number(inv.grandTotal) || 0;
    totalRevenue += taxable;
    grossSalesWithTax += grand;
    outputCgst += Number(inv.cgstAmount) || 0;
    outputSgst += Number(inv.sgstAmount) || 0;
    outputIgst += Number(inv.igstAmount) || 0;
    outputGst += Number(inv.totalTax) || ((Number(inv.cgstAmount) || 0) + (Number(inv.sgstAmount) || 0) + (Number(inv.igstAmount) || 0));

    (inv.items || []).forEach((line) => {
      const key = String(line.description || '').trim().toLowerCase();
      const unitCost = invCostMap.get(key) || 0;
      cogs += (Number(line.quantity) || 0) * unitCost;
    });

    const st = String(inv.paymentStatus || 'UNPAID').toUpperCase();
    const mode = String(inv.paymentMode || '').toUpperCase();
    if (st === 'PAID') {
      if (mode.includes('UPI')) upi += grand;
      else if (mode.includes('CARD')) card += grand;
      else if (mode.includes('BANK') || mode.includes('NEFT') || mode.includes('RTGS')) bank += grand;
      else cash += grand;
    } else {
      creditPending += grand;
    }
  });

  let purchaseTaxable = 0;
  let purchaseItc = 0;
  purchases.forEach((inv) => {
    purchaseTaxable += Number(inv.taxableValue) || 0;
    purchaseItc += Number(inv.totalTax) || ((Number(inv.cgstAmount) || 0) + (Number(inv.sgstAmount) || 0) + (Number(inv.igstAmount) || 0));
  });

  let totalExpenses = 0;
  let expenseItc = 0;
  periodExpenses.forEach((exp) => {
    totalExpenses += Number(exp.amount) || 0;
    expenseItc += Number(exp.gstInput) || 0;
  });

  const grossProfit = round2(totalRevenue - cogs);
  const netProfit = round2(grossProfit - totalExpenses);
  const totalItc = round2(purchaseItc + expenseItc);
  const netGstPayable = round2(outputGst - totalItc);

  return {
    periodLabel: isAll ? 'All Time' : ym,
    periodInvoices,
    sales,
    purchases,
    periodExpenses,
    totalRevenue: round2(totalRevenue),
    grossSalesWithTax: round2(grossSalesWithTax),
    outputGst: round2(outputGst),
    outputCgst: round2(outputCgst),
    outputSgst: round2(outputSgst),
    outputIgst: round2(outputIgst),
    purchaseTaxable: round2(purchaseTaxable),
    purchaseItc: round2(purchaseItc),
    expenseItc: round2(expenseItc),
    totalItc,
    netGstPayable,
    cogs: round2(cogs),
    grossProfit,
    totalExpenses: round2(totalExpenses),
    netProfit,
    payments: { cash: round2(cash), upi: round2(upi), card: round2(card), bank: round2(bank), creditPending: round2(creditPending) }
  };
}

function buildCaSummaryText(r) {
  const b = appState.businessSettings;
  return [
    `*CA Monthly Summary — ${r.periodLabel}*`,
    `Business: ${b.companyName || 'My Business'}`,
    b.gstin ? `GSTIN: ${b.gstin}` : null,
    '--------------------------------',
    `• Taxable Sales: ${fmtInr(r.totalRevenue)} (${r.sales.length} bills)`,
    `• Gross Sales (Incl. GST): ${fmtInr(r.grossSalesWithTax)}`,
    `• COGS: ${fmtInr(r.cogs)}`,
    `• Gross Profit: ${fmtInr(r.grossProfit)}`,
    `• Operating Expenses: ${fmtInr(r.totalExpenses)} (${r.periodExpenses.length} entries)`,
    `• *${r.netProfit >= 0 ? 'Net Profit' : 'Net Loss'}: ${fmtInr(r.netProfit)}*`,
    '--------------------------------',
    `• Output GST (Sales): ${fmtInr(r.outputGst)}`,
    `• Purchase + Expense ITC: ${fmtInr(r.totalItc)}`,
    `• *${r.netGstPayable >= 0 ? 'Net GST Payable' : 'Excess ITC Credit'}: ${fmtInr(Math.abs(r.netGstPayable))}*`,
    'Generated via KhataBill Desktop'
  ].filter(Boolean).join('\n');
}

function buildCaCsvPack(r) {
  const b = appState.businessSettings;
  const lines = [
    '\uFEFFKHATABILL DESKTOP - CA ACCOUNTANT PACK (EXCEL / CSV)',
    `Business,${safeCsvCell(b.companyName || 'My Business')}`,
    `GSTIN,${safeCsvCell(b.gstin || 'N/A')}`,
    `Period,${safeCsvCell(r.periodLabel)}`,
    '',
    '=== 1. GSTR-1 SALES REGISTER ===',
    'Invoice No,Date,Customer Name,Buyer GSTIN,Place of Supply,Supply Type,Taxable Value,CGST,SGST,IGST,Total Tax,Invoice Total,Payment Status,Payment Mode'
  ];
  r.sales.forEach((inv) => {
    const supply = String(inv.buyerGstin || '').trim().length === 15 ? 'B2B' : 'B2C';
    lines.push([
      safeCsvCell(inv.invoiceNumber), safeCsvCell(inv.invoiceDate), safeCsvCell(inv.buyerName),
      safeCsvCell(inv.buyerGstin || ''), safeCsvCell(inv.buyerState || b.state), supply,
      round2(inv.taxableValue).toFixed(2), round2(inv.cgstAmount).toFixed(2), round2(inv.sgstAmount).toFixed(2),
      round2(inv.igstAmount).toFixed(2), round2(inv.totalTax).toFixed(2), round2(inv.grandTotal).toFixed(2),
      safeCsvCell(inv.paymentStatus || 'UNPAID'), safeCsvCell(inv.paymentMode || '')
    ].join(','));
  });
  lines.push('', '=== 2. PURCHASE & OPERATING EXPENSES (ITC) ===');
  lines.push('Date,Title,Category,Mode,Receipt Ref,Amount (INR),GST Input ITC (INR),Notes');
  r.periodExpenses.forEach((e) => {
    lines.push([
      safeCsvCell(e.date), safeCsvCell(e.title), safeCsvCell(e.category), safeCsvCell(e.paymentMode),
      safeCsvCell(e.receiptRef || ''), round2(e.amount).toFixed(2), round2(e.gstInput || 0).toFixed(2), safeCsvCell(e.notes || '')
    ].join(','));
  });
  lines.push('', '=== 3. PROFIT & LOSS STATEMENT ===', 'Particulars,Amount (INR)');
  lines.push(`Net Taxable Sales,${r.totalRevenue.toFixed(2)}`);
  lines.push(`Cost of Goods Sold (COGS),${r.cogs.toFixed(2)}`);
  lines.push(`Gross Profit,${r.grossProfit.toFixed(2)}`);
  lines.push(`Operating Expenses,${r.totalExpenses.toFixed(2)}`);
  lines.push(`Net Profit / Loss,${r.netProfit.toFixed(2)}`);
  lines.push(`Output GST,${r.outputGst.toFixed(2)}`);
  lines.push(`Total Input Tax Credit (ITC),${r.totalItc.toFixed(2)}`);
  lines.push(`Net GST Payable / Credit,${r.netGstPayable.toFixed(2)}`);
  return lines.join('\n');
}

function buildTallyXml(r) {
  const company = xmlEsc(appState.businessSettings.companyName || 'My Business');
  const ledgers = new Map();
  const reg = (name, parent, gstin = '') => {
    const k = name.trim().toLowerCase();
    if (!k) return;
    if (!ledgers.has(k)) ledgers.set(k, { name: name.trim(), parent, gstin });
  };
  r.periodInvoices.forEach((inv) => {
    const isSale = (inv.billType || 'SALE').toUpperCase() === 'SALE';
    reg(inv.buyerName || (isSale ? 'Cash Sales' : 'Cash Purchase'), isSale ? 'Sundry Debtors' : 'Sundry Creditors', inv.buyerGstin || '');
    reg(isSale ? 'Sales Account' : 'Purchase Account', isSale ? 'Sales Accounts' : 'Purchase Accounts');
    if ((Number(inv.cgstAmount) || 0) > 0) reg(isSale ? 'Output CGST' : 'Input CGST', 'Duties & Taxes');
    if ((Number(inv.sgstAmount) || 0) > 0) reg(isSale ? 'Output SGST' : 'Input SGST', 'Duties & Taxes');
    if ((Number(inv.igstAmount) || 0) > 0) reg(isSale ? 'Output IGST' : 'Input IGST', 'Duties & Taxes');
  });

  const out = [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<ENVELOPE>',
    '  <HEADER><TALLYREQUEST>Import Data</TALLYREQUEST></HEADER>',
    '  <BODY><IMPORTDATA>',
    `    <REQUESTDESC><REPORTNAME>All Masters</REPORTNAME><STATICVARIABLES><SVCURRENTCOMPANY>${company}</SVCURRENTCOMPANY></STATICVARIABLES></REQUESTDESC>`,
    '    <REQUESTDATA>'
  ];

  ledgers.forEach((m) => {
    out.push('      <TALLYMESSAGE xmlns:UDF="TallyUDF">');
    out.push(`        <LEDGER NAME="${xmlEsc(m.name)}" ACTION="Create"><NAME>${xmlEsc(m.name)}</NAME><PARENT>${xmlEsc(m.parent)}</PARENT>${m.gstin ? `<PARTYGSTIN>${xmlEsc(m.gstin)}</PARTYGSTIN>` : ''}</LEDGER>`);
    out.push('      </TALLYMESSAGE>');
  });

  r.periodInvoices.forEach((inv) => {
    const isSale = (inv.billType || 'SALE').toUpperCase() === 'SALE';
    const vType = isSale ? 'Sales' : 'Purchase';
    const party = xmlEsc(inv.buyerName || 'Cash');
    const grand = round2(inv.grandTotal);
    const taxable = round2(inv.taxableValue || grand);
    const entry = (name, pos, amt) =>
      `          <ALLLEDGERENTRIES.LIST><LEDGERNAME>${name}</LEDGERNAME><ISDEEMEDPOSITIVE>${pos ? 'Yes' : 'No'}</ISDEEMEDPOSITIVE><AMOUNT>${amt.toFixed(2)}</AMOUNT></ALLLEDGERENTRIES.LIST>`;

    out.push('      <TALLYMESSAGE xmlns:UDF="TallyUDF">');
    out.push(`        <VOUCHER VCHTYPE="${vType}" ACTION="Create">`);
    out.push(`          <DATE>${toTallyDate(inv.invoiceDate)}</DATE>`);
    out.push(`          <VOUCHERTYPENAME>${vType}</VOUCHERTYPENAME>`);
    out.push(`          <VOUCHERNUMBER>${xmlEsc(inv.invoiceNumber || '')}</VOUCHERNUMBER>`);
    out.push(`          <PARTYLEDGERNAME>${party}</PARTYLEDGERNAME>`);
    if (isSale) {
      out.push(entry(party, true, -grand));
      out.push(entry('Sales Account', false, taxable));
      if (Number(inv.cgstAmount) > 0) out.push(entry('Output CGST', false, round2(inv.cgstAmount)));
      if (Number(inv.sgstAmount) > 0) out.push(entry('Output SGST', false, round2(inv.sgstAmount)));
      if (Number(inv.igstAmount) > 0) out.push(entry('Output IGST', false, round2(inv.igstAmount)));
    } else {
      out.push(entry(party, false, grand));
      out.push(entry('Purchase Account', true, -taxable));
      if (Number(inv.cgstAmount) > 0) out.push(entry('Input CGST', true, -round2(inv.cgstAmount)));
      if (Number(inv.sgstAmount) > 0) out.push(entry('Input SGST', true, -round2(inv.sgstAmount)));
      if (Number(inv.igstAmount) > 0) out.push(entry('Input IGST', true, -round2(inv.igstAmount)));
    }
    out.push('        </VOUCHER>');
    out.push('      </TALLYMESSAGE>');
  });

  out.push('    </REQUESTDATA></IMPORTDATA></BODY></ENVELOPE>');
  return out.join('\n');
}

/* ---------- File Save / Import Helpers ---------- */

async function saveTextDownload(fileName, content, filters) {
  if (hasElectron) {
    const res = await window.khatabillDesktop.saveTextFile(fileName, content, filters);
    if (res && res.saved) showToast(`Saved: ${fileName}`);
    return;
  }
  const blob = new Blob([content], { type: 'text/plain;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  a.click();
  URL.revokeObjectURL(url);
  showToast(`Downloaded: ${fileName}`);
}

async function exportBackupJson() {
  const payload = {
    format: 'khatabill_backup_v1',
    app: 'KhataBill Desktop',
    exportedAt: new Date().toISOString(),
    latestInvoiceCounter: appState.latestInvoiceCounter,
    businessSettings: appState.businessSettings,
    parties: appState.parties,
    inventory: appState.inventory,
    invoices: appState.invoices,
    expenses: appState.expenses,
    partyPayments: appState.partyPayments
  };
  const dateStr = new Date().toISOString().slice(0, 10);
  await saveTextDownload(`billing_backup_${dateStr}.json`, JSON.stringify(payload, null, 2), [
    { name: 'KhataBill Backup (JSON)', extensions: ['json'] }
  ]);
}

async function importBackupJson() {
  try {
    let rawText = '';
    if (hasElectron) {
      const res = await window.khatabillDesktop.openBackupFile();
      if (!res || res.canceled) return;
      rawText = res.content;
    } else {
      const input = document.createElement('input');
      input.type = 'file';
      input.accept = '.json';
      await new Promise((resolve) => {
        input.onchange = async () => {
          if (input.files && input.files[0]) rawText = await input.files[0].text();
          resolve();
        };
        input.click();
      });
      if (!rawText) return;
    }
    const parsed = JSON.parse(rawText);
    mergeBackupIntoState(parsed, false);
    await persistState();
    showToast(`Backup imported! ${appState.invoices.length} bills, ${appState.parties.length} parties, ${appState.inventory.length} items.`);
    render();
  } catch (err) {
    showToast('Backup import failed: ' + (err.message || 'Invalid JSON'));
  }
}

/* ---------- Invoice Print / PDF ---------- */

async function printOrSaveInvoice(inv, asPdf = false) {
  const b = appState.businessSettings;
  const rowsHtml = (inv.items || []).map((it, idx) => `
    <tr>
      <td>${idx + 1}</td>
      <td>${esc(it.description)}</td>
      <td>${esc(it.hsnSac || '-')}</td>
      <td class="num">${esc(it.quantity)} ${esc(it.unit || 'PCS')}</td>
      <td class="num">${fmtInr(it.rate)}</td>
      <td class="num">${esc(it.gstRate || 0)}%</td>
      <td class="num">${fmtInr(it.lineTotal || (it.quantity * it.rate))}</td>
    </tr>
  `).join('');

  document.getElementById('printSheet').innerHTML = `
    <div style="border:2px solid #0f172a;padding:16px;">
      <div style="display:flex;justify-content:space-between;border-bottom:2px solid #0f172a;padding-bottom:10px;margin-bottom:10px;">
        <div>
          <h2 style="margin:0;">${esc(b.companyName || 'My Business')}</h2>
          <div>${esc([b.address, b.city, b.state].filter(Boolean).join(', '))}</div>
          <div>${b.gstin ? 'GSTIN: ' + esc(b.gstin) : ''} ${b.mobile ? ' | Ph: ' + esc(b.mobile) : ''}</div>
        </div>
        <div style="text-align:right;">
          <h3 style="margin:0;">TAX INVOICE</h3>
          <div><strong>Invoice No:</strong> ${esc(inv.invoiceNumber)}</div>
          <div><strong>Date:</strong> ${esc(inv.invoiceDate)}</div>
          <div><strong>Type:</strong> ${esc(inv.billType || 'SALE')}</div>
        </div>
      </div>
      <div style="margin-bottom:12px;">
        <strong>Bill To:</strong> ${esc(inv.buyerName)}<br/>
        ${inv.buyerAddress ? esc(inv.buyerAddress) + '<br/>' : ''}
        ${inv.buyerState ? 'State: ' + esc(inv.buyerState) : ''} ${inv.buyerGstin ? ' | GSTIN: ' + esc(inv.buyerGstin) : ''}
      </div>
      <table>
        <thead>
          <tr><th>#</th><th>Item Description</th><th>HSN/SAC</th><th class="num">Qty</th><th class="num">Rate</th><th class="num">GST %</th><th class="num">Total</th></tr>
        </thead>
        <tbody>${rowsHtml}</tbody>
      </table>
      <div style="display:flex;justify-content:space-between;margin-top:14px;">
        <div style="max-width:55%;font-size:11px;">
          ${b.bankName ? `<strong>Bank Details:</strong> ${esc(b.bankName)} | A/C: ${esc(b.accountNo)} | IFSC: ${esc(b.ifscCode)}<br/>` : ''}
          <strong>Payment Status:</strong> ${esc(inv.paymentStatus || 'UNPAID')} ${inv.paymentMode ? '(' + esc(inv.paymentMode) + ')' : ''}
        </div>
        <table style="width:260px;">
          <tr><td>Taxable Value</td><td class="num">${fmtInr(inv.taxableValue)}</td></tr>
          ${Number(inv.cgstAmount) > 0 ? `<tr><td>CGST</td><td class="num">${fmtInr(inv.cgstAmount)}</td></tr>` : ''}
          ${Number(inv.sgstAmount) > 0 ? `<tr><td>SGST</td><td class="num">${fmtInr(inv.sgstAmount)}</td></tr>` : ''}
          ${Number(inv.igstAmount) > 0 ? `<tr><td>IGST</td><td class="num">${fmtInr(inv.igstAmount)}</td></tr>` : ''}
          <tr><td>Round Off</td><td class="num">${fmtInr(inv.roundOff || 0)}</td></tr>
          <tr><th>Grand Total</th><th class="num">${fmtInr(inv.grandTotal)}</th></tr>
        </table>
      </div>
    </div>
  `;

  if (asPdf && hasElectron) {
    const res = await window.khatabillDesktop.savePdf(`Invoice_${inv.invoiceNumber}.pdf`);
    if (res && res.saved) showToast('PDF Saved!');
  } else if (hasElectron) {
    await window.khatabillDesktop.printPage();
  } else {
    window.print();
  }
}

/* ---------- Screen Renderers ---------- */

function render() {
  document.querySelectorAll('.nav-btn').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.tab === currentTab);
  });
  const titles = {
    dashboard: 'Dashboard',
    newBill: 'New GST Tax Invoice',
    bills: 'All Invoices & Bills',
    parties: 'Customers & Khata Ledger',
    stock: 'Stock & Inventory',
    expenses: 'Expense Manager',
    reports: 'Monthly Reports, P&L & CA',
    settings: 'Business Settings & Security'
  };
  document.getElementById('pageTitle').textContent = titles[currentTab] || 'KhataBill Desktop';
  const root = document.getElementById('mainContent');

  if (currentTab === 'dashboard') renderDashboard(root);
  else if (currentTab === 'newBill') renderNewBill(root);
  else if (currentTab === 'bills') renderBills(root);
  else if (currentTab === 'parties') renderParties(root);
  else if (currentTab === 'stock') renderStock(root);
  else if (currentTab === 'expenses') renderExpenses(root);
  else if (currentTab === 'reports') renderReports(root);
  else if (currentTab === 'settings') renderSettings(root);
}

function renderDashboard(root) {
  const report = computeMonthlyReport('ALL');
  const lowStock = appState.inventory.filter((i) => Number(i.currentStock) <= Number(i.minStockAlert || 5));
  const recent = sortInvoicesDesc(appState.invoices).slice(0, 8);

  root.innerHTML = `
    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-label">Total Sales (Incl. GST)</div>
        <div class="kpi-val text-blue">${fmtInr(report.grossSalesWithTax)}</div>
        <div class="kpi-sub">${appState.invoices.length} total bill(s) (${report.sales.length} sale)</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">Pending Udhaar (To Collect)</div>
        <div class="kpi-val text-red">${fmtInr(report.payments.creditPending)}</div>
        <div class="kpi-sub">Unpaid / credit bills</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">Operating Expenses</div>
        <div class="kpi-val text-amber">${fmtInr(report.totalExpenses)}</div>
        <div class="kpi-sub">${report.periodExpenses.length} expense entry(s)</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">Net Profit / Loss</div>
        <div class="kpi-val ${report.netProfit >= 0 ? 'text-green' : 'text-red'}">${fmtInr(report.netProfit)}</div>
        <div class="kpi-sub">${lowStock.length} low-stock alert(s)</div>
      </div>
    </div>

    <div class="card">
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;">
        <h2 style="margin:0;">Recent Invoices</h2>
        <button class="btn btn-primary btn-sm" id="dashNewBill">+ Create Bill</button>
      </div>
      ${recent.length === 0 ? '<p style="color:var(--muted);">No invoices yet. Create a GST bill or click "Import Android Backup" on the left sidebar to load your phone bills instantly!</p>' : `
        <table>
          <thead><tr><th>Invoice No</th><th>Date</th><th>Party</th><th>Status</th><th class="num">Total</th><th>Actions</th></tr></thead>
          <tbody>
            ${recent.map((inv) => `
              <tr>
                <td><strong>${esc(inv.invoiceNumber)}</strong></td>
                <td>${esc(inv.invoiceDate)}</td>
                <td>${esc(inv.buyerName)}</td>
                <td><span class="pill ${inv.paymentStatus === 'PAID' ? 'pill-paid' : 'pill-unpaid'}">${esc(inv.paymentStatus || 'UNPAID')}</span></td>
                <td class="num"><strong>${fmtInr(inv.grandTotal)}</strong></td>
                <td>
                  <button class="btn btn-sm" data-pdf="${esc(inv.id)}">PDF</button>
                  <button class="btn btn-sm" data-print="${esc(inv.id)}">Print</button>
                </td>
              </tr>
            `).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;

  document.getElementById('dashNewBill')?.addEventListener('click', () => { currentTab = 'newBill'; render(); });
  root.querySelectorAll('[data-pdf]').forEach((b) => b.addEventListener('click', () => {
    const inv = appState.invoices.find((x) => x.id === b.dataset.pdf);
    if (inv) printOrSaveInvoice(inv, true);
  }));
  root.querySelectorAll('[data-print]').forEach((b) => b.addEventListener('click', () => {
    const inv = appState.invoices.find((x) => x.id === b.dataset.print);
    if (inv) printOrSaveInvoice(inv, false);
  }));
}

function renderNewBill(root) {
  const b = appState.businessSettings;
  const nextNo = suggestNextDesktopInvoiceNumber('SALE');
  const missingGaps = findMissingSaleInvoiceNumbers(appState.invoices, 6);

  root.innerHTML = `
    <div class="card">
      <h2>Create GST Tax Invoice</h2>
      <div class="form-grid">
        <div class="field"><label>Invoice Number (Sequential — No Skip)</label><input id="invNo" value="${esc(nextNo)}" /></div>
        <div class="field"><label>Invoice Date (DD/MM/YYYY)</label><input id="invDate" value="${esc(todayDisplay())}" /></div>
        <div class="field"><label>Bill Type</label>
          <select id="invType"><option value="SALE">Sale Invoice</option><option value="PURCHASE">Purchase Bill</option></select>
        </div>
        <div class="field"><label>Payment Status</label>
          <select id="invStatus"><option value="PAID">PAID</option><option value="UNPAID">UNPAID (Credit)</option><option value="PARTIAL">PARTIAL</option></select>
        </div>
        <div class="field"><label>Payment Mode</label>
          <select id="invMode"><option value="Cash">Cash</option><option value="UPI">UPI</option><option value="Bank">Bank / NEFT</option><option value="Card">Card</option></select>
        </div>
      </div>
      ${missingGaps.length > 0 ? `
        <div style="margin-top:10px;padding:10px 12px;border-radius:10px;background:#fff7ed;border:1px solid #fed7aa;display:flex;flex-wrap:wrap;align-items:center;gap:8px;">
          <span style="font-size:12px;font-weight:700;color:#9a3412;">Beech ke chhoote hue bill # (click karke bharein):</span>
          ${missingGaps.map((g) => `<button type="button" class="btn btn-sm" data-fill-gap="${esc(g)}">#${esc(g)}</button>`).join('')}
        </div>
      ` : ''}
      <div id="invSeqError" style="display:none;margin-top:8px;padding:10px 12px;border-radius:10px;background:#fef2f2;border:1px solid #fecaca;color:#b91c1c;font-size:13px;font-weight:600;"></div>

      <h3 style="margin-top:18px;">Party / Customer Details (Auto-saved to Customers)</h3>
      <div class="form-grid">
        <div class="field"><label>Party Name *</label><input id="buyerName" list="partyDatalist" placeholder="Enter or pick customer" />
          <datalist id="partyDatalist">${appState.parties.map((p) => `<option value="${esc(p.name)}"></option>`).join('')}</datalist>
        </div>
        <div class="field"><label>Buyer GSTIN</label><input id="buyerGstin" placeholder="Optional 15-digit GSTIN" /></div>
        <div class="field"><label>Buyer Mobile</label><input id="buyerMobile" placeholder="10-digit mobile" /></div>
        <div class="field"><label>Place of Supply (State)</label>
          <select id="buyerState">${INDIAN_STATES.map((s) => `<option value="${esc(s)}" ${s === (b.state || 'Rajasthan') ? 'selected' : ''}>${esc(s)}</option>`).join('')}</select>
        </div>
        <div class="field"><label>Billing Address</label><input id="buyerAddress" placeholder="Address" /></div>
      </div>

      <div style="display:flex;justify-content:space-between;align-items:center;margin-top:18px;margin-bottom:8px;">
        <h3 style="margin:0;">Invoice Line Items (Auto-updates Stock)</h3>
        <button class="btn btn-sm" id="addLineBtn">+ Add Item Row</button>
      </div>
      <datalist id="stockDatalist">${appState.inventory.map((i) => `<option value="${esc(i.name)}"></option>`).join('')}</datalist>
      <table>
        <thead><tr><th>Item Description</th><th>HSN</th><th>Qty</th><th>Unit</th><th>Rate (₹)</th><th>GST %</th><th class="num">Total</th><th></th></tr></thead>
        <tbody id="lineItemsBody"></tbody>
      </table>

      <div style="display:flex;justify-content:space-between;align-items:center;margin-top:18px;">
        <div id="liveTotals" style="font-size:14px;font-weight:600;"></div>
        <button class="btn btn-primary" id="saveInvoiceBtn">💾 Save Invoice &amp; Update Stock</button>
      </div>
    </div>
  `;

  document.getElementById('buyerName').addEventListener('change', (e) => {
    const match = appState.parties.find((p) => p.name.toLowerCase() === e.target.value.trim().toLowerCase());
    if (match) {
      document.getElementById('buyerGstin').value = match.gstin || '';
      document.getElementById('buyerMobile').value = match.mobile || '';
      document.getElementById('buyerAddress').value = match.address || '';
      if (match.state) document.getElementById('buyerState').value = match.state;
    }
  });

  function renderLines() {
    const tbody = document.getElementById('lineItemsBody');
    tbody.innerHTML = draftLineItems.map((it, idx) => {
      const taxable = round2((Number(it.quantity) || 0) * (Number(it.rate) || 0));
      const tax = round2(taxable * (Number(it.gstRate) || 0) / 100);
      return `
        <tr>
          <td><input data-idx="${idx}" data-field="description" list="stockDatalist" value="${esc(it.description)}" style="width:100%;padding:6px;" /></td>
          <td><input data-idx="${idx}" data-field="hsnSac" value="${esc(it.hsnSac)}" style="width:80px;padding:6px;" /></td>
          <td><input type="number" step="0.01" data-idx="${idx}" data-field="quantity" value="${esc(it.quantity)}" style="width:72px;padding:6px;" /></td>
          <td><input data-idx="${idx}" data-field="unit" value="${esc(it.unit)}" style="width:65px;padding:6px;" /></td>
          <td><input type="number" step="0.01" data-idx="${idx}" data-field="rate" value="${esc(it.rate)}" style="width:92px;padding:6px;" /></td>
          <td><input type="number" step="0.5" data-idx="${idx}" data-field="gstRate" value="${esc(it.gstRate)}" style="width:64px;padding:6px;" /></td>
          <td class="num"><strong>${fmtInr(taxable + tax)}</strong></td>
          <td>${draftLineItems.length > 1 ? `<button class="btn btn-sm btn-danger" data-rm="${idx}">×</button>` : ''}</td>
        </tr>
      `;
    }).join('');

    tbody.querySelectorAll('input').forEach((inp) => {
      inp.addEventListener('change', () => {
        const idx = Number(inp.dataset.idx);
        const f = inp.dataset.field;
        draftLineItems[idx][f] = ['quantity', 'rate', 'gstRate'].includes(f) ? Number(inp.value) || 0 : inp.value;
        if (f === 'description') {
          const item = appState.inventory.find((x) => x.name.toLowerCase() === inp.value.trim().toLowerCase());
          if (item) {
            draftLineItems[idx].hsnSac = item.hsnSac || '';
            draftLineItems[idx].unit = item.unit || 'PCS';
            draftLineItems[idx].rate = Number(item.saleRate) || 0;
            draftLineItems[idx].gstRate = Number(item.gstRate) || 0;
          }
        }
        renderLines();
      });
    });
    tbody.querySelectorAll('[data-rm]').forEach((btn) => btn.addEventListener('click', () => {
      draftLineItems.splice(Number(btn.dataset.rm), 1);
      renderLines();
    }));

    const summary = calcDraftTotals();
    document.getElementById('liveTotals').textContent =
      `Taxable: ${fmtInr(summary.taxableValue)}  |  GST (${summary.taxType}): ${fmtInr(summary.totalTax)}  |  Grand Total: ${fmtInr(summary.grandTotal)}`;
  }

  function calcDraftTotals() {
    const sellerState = (appState.businessSettings.state || 'Rajasthan').trim().toLowerCase();
    const buyerState = (document.getElementById('buyerState')?.value || sellerState).trim().toLowerCase();
    const isInterState = sellerState !== buyerState;
    let taxableValue = 0, totalTax = 0, totalQty = 0;
    const computedItems = draftLineItems.filter((x) => x.description.trim()).map((x) => {
      const qty = Number(x.quantity) || 0;
      const rate = Number(x.rate) || 0;
      const gst = Number(x.gstRate) || 0;
      const taxable = round2(qty * rate);
      const tax = round2(taxable * gst / 100);
      taxableValue += taxable;
      totalTax += tax;
      totalQty += qty;
      return { ...x, quantity: qty, rate, gstRate: gst, taxableAmount: taxable, taxAmount: tax, lineTotal: round2(taxable + tax) };
    });
    const rawGrand = taxableValue + totalTax;
    const grandTotal = Math.round(rawGrand);
    const roundOff = round2(grandTotal - rawGrand);
    return {
      items: computedItems,
      taxType: totalTax === 0 ? 'EXEMPT' : (isInterState ? 'IGST' : 'CGST_SGST'),
      totalQty: round2(totalQty),
      taxableValue: round2(taxableValue),
      cgstAmount: isInterState ? 0 : round2(totalTax / 2),
      sgstAmount: isInterState ? 0 : round2(totalTax - round2(totalTax / 2)),
      igstAmount: isInterState ? round2(totalTax) : 0,
      totalTax: round2(totalTax),
      roundOff,
      grandTotal
    };
  }

  document.getElementById('addLineBtn').addEventListener('click', () => {
    draftLineItems.push({ description: '', hsnSac: '', quantity: 1, unit: 'PCS', rate: 0, gstRate: 18 });
    renderLines();
  });

  root.querySelectorAll('[data-fill-gap]').forEach((btn) => {
    btn.addEventListener('click', () => {
      document.getElementById('invNo').value = btn.dataset.fillGap;
      const errBox = document.getElementById('invSeqError');
      if (errBox) errBox.style.display = 'none';
    });
  });

  document.getElementById('invType').addEventListener('change', (e) => {
    document.getElementById('invNo').value = suggestNextDesktopInvoiceNumber(e.target.value);
    const errBox = document.getElementById('invSeqError');
    if (errBox) errBox.style.display = 'none';
  });

  document.getElementById('saveInvoiceBtn').addEventListener('click', async () => {
    const invoiceNumber = document.getElementById('invNo').value.trim();
    const buyerName = document.getElementById('buyerName').value.trim();
    const billType = document.getElementById('invType').value;
    const totals = calcDraftTotals();
    const errBox = document.getElementById('invSeqError');
    if (!invoiceNumber || !buyerName || totals.items.length === 0) {
      showToast('Enter Invoice Number, Party Name, and at least 1 item.');
      return;
    }
    const seqCheck = validateDesktopInvoiceNumber(invoiceNumber, billType);
    if (!seqCheck.valid) {
      if (errBox) {
        errBox.textContent = seqCheck.error;
        errBox.style.display = 'block';
      }
      showToast(seqCheck.error);
      return;
    }
    if (errBox) errBox.style.display = 'none';

    const inv = {
      id: uid(),
      invoiceNumber,
      invoiceDate: document.getElementById('invDate').value.trim() || todayDisplay(),
      billType,
      paymentStatus: document.getElementById('invStatus').value,
      paymentMode: document.getElementById('invMode').value,
      buyerName,
      buyerGstin: document.getElementById('buyerGstin').value.trim().toUpperCase(),
      buyerMobile: document.getElementById('buyerMobile').value.trim(),
      buyerState: document.getElementById('buyerState').value,
      buyerAddress: document.getElementById('buyerAddress').value.trim(),
      stockUpdated: true,
      ...totals
    };

    // Auto-add Party if not present
    if (!appState.parties.some((p) => p.name.toLowerCase() === buyerName.toLowerCase())) {
      appState.parties.push({
        id: uid(),
        name: buyerName,
        partyType: billType === 'PURCHASE' ? 'SUPPLIER' : 'BUYER',
        gstin: inv.buyerGstin,
        mobile: inv.buyerMobile,
        state: inv.buyerState,
        address: inv.buyerAddress
      });
    }

    // Auto-add & update Inventory Stock
    totals.items.forEach((line) => {
      const idx = appState.inventory.findIndex((i) => i.name.toLowerCase() === line.description.toLowerCase());
      const delta = billType === 'PURCHASE' ? line.quantity : -line.quantity;
      if (idx >= 0) {
        appState.inventory[idx].currentStock = round2((Number(appState.inventory[idx].currentStock) || 0) + delta);
      } else {
        appState.inventory.push({
          id: uid(),
          name: line.description,
          hsnSac: line.hsnSac || '',
          unit: line.unit || 'PCS',
          currentStock: round2(delta),
          minStockAlert: 5,
          saleRate: line.rate,
          purchaseRate: 0,
          gstRate: line.gstRate
        });
      }
    });

    appState.invoices = sortInvoicesDesc([inv, ...appState.invoices]);
    const highestSale = appState.invoices
      .filter((i) => (i.billType || 'SALE').toUpperCase() === 'SALE')
      .map((i) => parseInvoiceNumberParts(i.invoiceNumber))
      .filter(Boolean)
      .reduce((m, p) => Math.max(m, p.number), 0);
    if (highestSale > 0) {
      appState.latestInvoiceCounter = highestSale + 1;
      appState.businessSettings.nextInvoiceNumber = appState.latestInvoiceCounter;
    }
    draftLineItems = [{ description: '', hsnSac: '', quantity: 1, unit: 'PCS', rate: 0, gstRate: 18 }];
    await persistState();
    showToast(`Invoice #${inv.invoiceNumber} saved!`);
    currentTab = 'bills';
    render();
  });

  renderLines();
}

function renderBills(root) {
  root.innerHTML = `
    <div class="card">
      <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;margin-bottom:12px;">
        <input id="billSearch" placeholder="Search invoice no, party name, GSTIN..." style="flex:1;padding:9px 12px;border:1px solid var(--border);border-radius:9px;" />
        <button class="btn btn-primary" id="billsNewBtn">+ New Bill</button>
      </div>
      <div id="billsTableWrap"></div>
    </div>
  `;

  function draw(query = '') {
    const q = query.trim().toLowerCase();
    const list = sortInvoicesDesc(appState.invoices).filter((i) =>
      !q ||
      String(i.invoiceNumber || '').toLowerCase().includes(q) ||
      String(i.buyerName || '').toLowerCase().includes(q) ||
      String(i.buyerGstin || '').toLowerCase().includes(q)
    );
    const wrap = document.getElementById('billsTableWrap');
    if (list.length === 0) {
      wrap.innerHTML = '<p style="color:var(--muted);">No matching bills found.</p>';
      return;
    }
    wrap.innerHTML = `
      <table>
        <thead><tr><th>Invoice No</th><th>Date</th><th>Type</th><th>Party</th><th>Status</th><th class="num">Total</th><th>Actions</th></tr></thead>
        <tbody>
          ${list.map((inv) => `
            <tr>
              <td><strong>${esc(inv.invoiceNumber)}</strong></td>
              <td>${esc(inv.invoiceDate)}</td>
              <td><span class="pill pill-info">${esc(inv.billType || 'SALE')}</span></td>
              <td>${esc(inv.buyerName)}</td>
              <td><span class="pill ${inv.paymentStatus === 'PAID' ? 'pill-paid' : 'pill-unpaid'}">${esc(inv.paymentStatus || 'UNPAID')}</span></td>
              <td class="num"><strong>${fmtInr(inv.grandTotal)}</strong></td>
              <td style="white-space:nowrap;">
                ${inv.paymentStatus !== 'PAID' ? `<button class="btn btn-sm btn-emerald" data-mark-paid="${esc(inv.id)}">Mark Paid</button>` : ''}
                <button class="btn btn-sm" data-pdf="${esc(inv.id)}">PDF</button>
                <button class="btn btn-sm" data-print="${esc(inv.id)}">Print</button>
                <button class="btn btn-sm btn-danger" data-del="${esc(inv.id)}">Del</button>
              </td>
            </tr>
          `).join('')}
        </tbody>
      </table>
    `;
    wrap.querySelectorAll('[data-mark-paid]').forEach((b) => b.addEventListener('click', async () => {
      const inv = appState.invoices.find((x) => x.id === b.dataset.markPaid);
      if (inv) { inv.paymentStatus = 'PAID'; await persistState(); draw(document.getElementById('billSearch').value); showToast('Marked as PAID'); }
    }));
    wrap.querySelectorAll('[data-pdf]').forEach((b) => b.addEventListener('click', () => {
      const inv = appState.invoices.find((x) => x.id === b.dataset.pdf);
      if (inv) printOrSaveInvoice(inv, true);
    }));
    wrap.querySelectorAll('[data-print]').forEach((b) => b.addEventListener('click', () => {
      const inv = appState.invoices.find((x) => x.id === b.dataset.print);
      if (inv) printOrSaveInvoice(inv, false);
    }));
    wrap.querySelectorAll('[data-del]').forEach((b) => b.addEventListener('click', async () => {
      appState.invoices = appState.invoices.filter((x) => x.id !== b.dataset.del);
      await persistState();
      draw(document.getElementById('billSearch').value);
      showToast('Bill deleted');
    }));
  }

  document.getElementById('billSearch').addEventListener('input', (e) => draw(e.target.value));
  document.getElementById('billsNewBtn').addEventListener('click', () => { currentTab = 'newBill'; render(); });
  draw();
}

function renderParties(root) {
  root.innerHTML = `
    <div class="card">
      <h2>Add Customer / Supplier</h2>
      <div class="form-grid">
        <div class="field"><label>Party Name *</label><input id="pName" /></div>
        <div class="field"><label>Type</label><select id="pType"><option value="BUYER">Customer (Buyer)</option><option value="SUPPLIER">Supplier</option><option value="BOTH">Both</option></select></div>
        <div class="field"><label>GSTIN</label><input id="pGstin" /></div>
        <div class="field"><label>Mobile</label><input id="pMobile" /></div>
        <div class="field"><label>State</label><select id="pState">${INDIAN_STATES.map((s) => `<option value="${esc(s)}">${esc(s)}</option>`).join('')}</select></div>
      </div>
      <div style="margin-top:12px;"><button class="btn btn-primary" id="addPartyBtn">+ Save Party</button></div>
    </div>
    <div class="card">
      <h2>Saved Parties &amp; Udhaar (${appState.parties.length})</h2>
      <table>
        <thead><tr><th>Name</th><th>Type</th><th>GSTIN</th><th>Mobile</th><th class="num">Pending Udhaar</th><th></th></tr></thead>
        <tbody>
          ${appState.parties.map((p) => {
            const pending = appState.invoices
              .filter((i) => i.buyerName.toLowerCase() === p.name.toLowerCase() && (i.paymentStatus || 'UNPAID') !== 'PAID')
              .reduce((s, i) => s + (Number(i.grandTotal) || 0), 0);
            return `
              <tr>
                <td><strong>${esc(p.name)}</strong></td>
                <td><span class="pill pill-info">${esc(p.partyType || 'BUYER')}</span></td>
                <td>${esc(p.gstin || '-')}</td>
                <td>${esc(p.mobile || '-')}</td>
                <td class="num ${pending > 0 ? 'text-red' : 'text-green'}"><strong>${fmtInr(pending)}</strong></td>
                <td><button class="btn btn-sm btn-danger" data-del-party="${esc(p.id)}">Delete</button></td>
              </tr>
            `;
          }).join('')}
        </tbody>
      </table>
    </div>
  `;
  document.getElementById('addPartyBtn').addEventListener('click', async () => {
    const name = document.getElementById('pName').value.trim();
    if (!name) return showToast('Enter party name');
    appState.parties.push({
      id: uid(),
      name,
      partyType: document.getElementById('pType').value,
      gstin: document.getElementById('pGstin').value.trim().toUpperCase(),
      mobile: document.getElementById('pMobile').value.trim(),
      state: document.getElementById('pState').value
    });
    await persistState();
    showToast('Party saved!');
    render();
  });
  root.querySelectorAll('[data-del-party]').forEach((b) => b.addEventListener('click', async () => {
    appState.parties = appState.parties.filter((x) => x.id !== b.dataset.delParty);
    await persistState();
    render();
  }));
}

function renderStock(root) {
  root.innerHTML = `
    <div class="card">
      <h2>Add / Update Inventory Item</h2>
      <div class="form-grid">
        <div class="field"><label>Item Name *</label><input id="sName" /></div>
        <div class="field"><label>HSN / SAC</label><input id="sHsn" /></div>
        <div class="field"><label>Unit</label><input id="sUnit" value="PCS" /></div>
        <div class="field"><label>Opening Stock</label><input type="number" id="sQty" value="0" /></div>
        <div class="field"><label>Purchase Cost (₹)</label><input type="number" id="sCost" value="0" /></div>
        <div class="field"><label>Selling Rate (₹)</label><input type="number" id="sSale" value="0" /></div>
        <div class="field"><label>GST %</label><input type="number" id="sGst" value="18" /></div>
      </div>
      <div style="margin-top:12px;"><button class="btn btn-primary" id="addStockBtn">+ Save Item</button></div>
    </div>
    <div class="card">
      <h2>Stock List (${appState.inventory.length})</h2>
      <table>
        <thead><tr><th>Item</th><th>HSN</th><th class="num">Stock</th><th class="num">Cost (₹)</th><th class="num">Sale (₹)</th><th class="num">GST %</th><th>Actions</th></tr></thead>
        <tbody>
          ${appState.inventory.map((it) => `
            <tr>
              <td><strong>${esc(it.name)}</strong></td>
              <td>${esc(it.hsnSac || '-')}</td>
              <td class="num ${Number(it.currentStock) <= Number(it.minStockAlert || 5) ? 'text-red' : 'text-green'}"><strong>${esc(it.currentStock)} ${esc(it.unit || 'PCS')}</strong></td>
              <td class="num">${fmtInr(it.purchaseRate || 0)}</td>
              <td class="num">${fmtInr(it.saleRate || 0)}</td>
              <td class="num">${esc(it.gstRate || 0)}%</td>
              <td>
                <button class="btn btn-sm btn-emerald" data-stock-in="${esc(it.id)}">+10 In</button>
                <button class="btn btn-sm btn-danger" data-del-stock="${esc(it.id)}">Del</button>
              </td>
            </tr>
          `).join('')}
        </tbody>
      </table>
    </div>
  `;
  document.getElementById('addStockBtn').addEventListener('click', async () => {
    const name = document.getElementById('sName').value.trim();
    if (!name) return showToast('Enter item name');
    appState.inventory.push({
      id: uid(),
      name,
      hsnSac: document.getElementById('sHsn').value.trim(),
      unit: document.getElementById('sUnit').value.trim() || 'PCS',
      currentStock: Number(document.getElementById('sQty').value) || 0,
      minStockAlert: 5,
      purchaseRate: Number(document.getElementById('sCost').value) || 0,
      saleRate: Number(document.getElementById('sSale').value) || 0,
      gstRate: Number(document.getElementById('sGst').value) || 0
    });
    await persistState();
    showToast('Item added to stock!');
    render();
  });
  root.querySelectorAll('[data-stock-in]').forEach((b) => b.addEventListener('click', async () => {
    const it = appState.inventory.find((x) => x.id === b.dataset.stockIn);
    if (it) { it.currentStock = round2((Number(it.currentStock) || 0) + 10); await persistState(); render(); showToast('Added +10 stock'); }
  }));
  root.querySelectorAll('[data-del-stock]').forEach((b) => b.addEventListener('click', async () => {
    appState.inventory = appState.inventory.filter((x) => x.id !== b.dataset.delStock);
    await persistState();
    render();
  }));
}

function renderExpenses(root) {
  root.innerHTML = `
    <div class="card">
      <h2>Add Operating Expense</h2>
      <div class="form-grid">
        <div class="field"><label>Title *</label><input id="eTitle" placeholder="e.g. Shop Rent, Electricity" /></div>
        <div class="field"><label>Category</label><select id="eCat">${EXPENSE_CATEGORIES.map((c) => `<option value="${c}">${c}</option>`).join('')}</select></div>
        <div class="field"><label>Amount (₹) *</label><input type="number" id="eAmt" /></div>
        <div class="field"><label>GST Input / ITC (₹)</label><input type="number" id="eGst" value="0" /></div>
        <div class="field"><label>Payment Mode</label><select id="eMode"><option value="CASH">CASH</option><option value="UPI">UPI</option><option value="BANK">BANK</option></select></div>
        <div class="field"><label>Date</label><input id="eDate" value="${esc(todayDisplay())}" /></div>
        <div class="field"><label>Receipt / Bill Ref</label><input id="eRef" placeholder="Optional" /></div>
      </div>
      <div style="margin-top:12px;"><button class="btn btn-primary" id="addExpBtn">+ Save Expense</button></div>
    </div>
    <div class="card">
      <h2>Logged Expenses (${appState.expenses.length})</h2>
      <table>
        <thead><tr><th>Date</th><th>Title</th><th>Category</th><th>Mode</th><th class="num">Amount</th><th class="num">GST ITC</th><th></th></tr></thead>
        <tbody>
          ${appState.expenses.map((e) => `
            <tr>
              <td>${esc(e.date)}</td>
              <td><strong>${esc(e.title)}</strong></td>
              <td><span class="pill pill-info">${esc(e.category)}</span></td>
              <td>${esc(e.paymentMode)}</td>
              <td class="num"><strong>${fmtInr(e.amount)}</strong></td>
              <td class="num text-green">${fmtInr(e.gstInput || 0)}</td>
              <td><button class="btn btn-sm btn-danger" data-del-exp="${esc(e.id)}">Del</button></td>
            </tr>
          `).join('')}
        </tbody>
      </table>
    </div>
  `;
  document.getElementById('addExpBtn').addEventListener('click', async () => {
    const title = document.getElementById('eTitle').value.trim();
    const amount = Number(document.getElementById('eAmt').value) || 0;
    if (!title || amount <= 0) return showToast('Enter expense title and amount > 0');
    appState.expenses.unshift({
      id: uid(),
      title,
      category: document.getElementById('eCat').value,
      amount: round2(amount),
      gstInput: round2(Number(document.getElementById('eGst').value) || 0),
      paymentMode: document.getElementById('eMode').value,
      date: document.getElementById('eDate').value.trim() || todayDisplay(),
      receiptRef: document.getElementById('eRef').value.trim(),
      notes: ''
    });
    await persistState();
    showToast('Expense logged!');
    render();
  });
  root.querySelectorAll('[data-del-exp]').forEach((b) => b.addEventListener('click', async () => {
    appState.expenses = appState.expenses.filter((x) => x.id !== b.dataset.delExp);
    await persistState();
    render();
  }));
}

function renderReports(root) {
  const r = computeMonthlyReport(reportMonthFilter);
  root.innerHTML = `
    <div class="card" style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:10px;">
      <div style="display:flex;align-items:center;gap:10px;">
        <label style="font-weight:600;">Report Period:</label>
        <input type="month" id="repMonthPicker" value="${reportMonthFilter === 'ALL' ? currentYearMonth() : esc(reportMonthFilter)}" style="padding:8px;border:1px solid var(--border);border-radius:8px;" />
        <button class="btn btn-sm ${reportMonthFilter === 'ALL' ? 'btn-primary' : ''}" id="repAllBtn">All Time</button>
      </div>
      <div style="display:flex;gap:8px;flex-wrap:wrap;">
        <button class="btn btn-emerald" id="repCaBtn">📤 CA Quick Share</button>
        <button class="btn" id="repCsvBtn">📊 Export CA Excel/CSV</button>
        <button class="btn" id="repTallyBtn">🧾 Export Tally XML</button>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card"><div class="kpi-label">Net Taxable Revenue</div><div class="kpi-val text-blue">${fmtInr(r.totalRevenue)}</div></div>
      <div class="kpi-card"><div class="kpi-label">Gross Profit (Rev - COGS)</div><div class="kpi-val text-green">${fmtInr(r.grossProfit)}</div></div>
      <div class="kpi-card"><div class="kpi-label">Operating Expenses</div><div class="kpi-val text-amber">${fmtInr(r.totalExpenses)}</div></div>
      <div class="kpi-card"><div class="kpi-label">${r.netProfit >= 0 ? 'Net Profit' : 'Net Loss'}</div><div class="kpi-val ${r.netProfit >= 0 ? 'text-green' : 'text-red'}">${fmtInr(r.netProfit)}</div></div>
    </div>

    <div class="card">
      <h2>Profit &amp; Loss &amp; GST Reconciliation (${esc(r.periodLabel)})</h2>
      <table>
        <tbody>
          <tr><td>Total Revenue (Net Taxable Sales)</td><td class="num"><strong>${fmtInr(r.totalRevenue)}</strong></td></tr>
          <tr><td>Less: Cost of Goods Sold (COGS)</td><td class="num">- ${fmtInr(r.cogs)}</td></tr>
          <tr><td><strong>Gross Profit</strong></td><td class="num"><strong>${fmtInr(r.grossProfit)}</strong></td></tr>
          <tr><td>Less: Operating Expenses</td><td class="num">- ${fmtInr(r.totalExpenses)}</td></tr>
          <tr><td><strong>${r.netProfit >= 0 ? 'Net Profit' : 'Net Loss'}</strong></td><td class="num ${r.netProfit >= 0 ? 'text-green' : 'text-red'}"><strong>${fmtInr(r.netProfit)}</strong></td></tr>
          <tr><td>Output GST Collected (Sales)</td><td class="num">${fmtInr(r.outputGst)}</td></tr>
          <tr><td>Total Input Tax Credit (Purchase + Expense ITC)</td><td class="num text-green">${fmtInr(r.totalItc)}</td></tr>
          <tr><td><strong>${r.netGstPayable >= 0 ? 'Net GST Payable' : 'Excess ITC Credit'}</strong></td><td class="num"><strong>${fmtInr(Math.abs(r.netGstPayable))}</strong></td></tr>
        </tbody>
      </table>
    </div>
  `;

  document.getElementById('repMonthPicker').addEventListener('change', (e) => { reportMonthFilter = e.target.value || currentYearMonth(); render(); });
  document.getElementById('repAllBtn').addEventListener('click', () => { reportMonthFilter = 'ALL'; render(); });
  document.getElementById('repCaBtn').addEventListener('click', () => openCaModal(r));
  document.getElementById('repCsvBtn').addEventListener('click', () =>
    saveTextDownload(`KhataBill_CA_Pack_${r.periodLabel}.csv`, buildCaCsvPack(r), [{ name: 'CSV / Excel', extensions: ['csv'] }])
  );
  document.getElementById('repTallyBtn').addEventListener('click', () =>
    saveTextDownload(`KhataBill_Tally_${r.periodLabel}.xml`, buildTallyXml(r), [{ name: 'Tally XML', extensions: ['xml'] }])
  );
}

function renderSettings(root) {
  const b = appState.businessSettings;
  const sec = appState.security;

  root.innerHTML = `
    <div class="card">
      <h2>Business Profile &amp; Bank Details</h2>
      <div class="form-grid">
        <div class="field"><label>Firm / Company Name</label><input id="bName" value="${esc(b.companyName)}" /></div>
        <div class="field"><label>GSTIN</label><input id="bGstin" value="${esc(b.gstin)}" /></div>
        <div class="field"><label>Mobile</label><input id="bMobile" value="${esc(b.mobile)}" /></div>
        <div class="field"><label>State</label><select id="bState">${INDIAN_STATES.map((s) => `<option value="${esc(s)}" ${s === b.state ? 'selected' : ''}>${esc(s)}</option>`).join('')}</select></div>
        <div class="field"><label>Address</label><input id="bAddr" value="${esc(b.address)}" /></div>
        <div class="field"><label>Bank Name</label><input id="bBank" value="${esc(b.bankName)}" /></div>
        <div class="field"><label>Account No</label><input id="bAcc" value="${esc(b.accountNo)}" /></div>
        <div class="field"><label>IFSC Code</label><input id="bIfsc" value="${esc(b.ifscCode)}" /></div>
        <div class="field"><label>Invoice Prefix</label><input id="bPrefix" value="${esc(b.invoicePrefix)}" /></div>
        <div class="field"><label>Next Invoice No</label><input type="number" id="bNext" value="${esc(appState.latestInvoiceCounter)}" /></div>
      </div>
      <div style="margin-top:12px;"><button class="btn btn-primary" id="saveBizBtn">💾 Save Business Profile</button></div>
    </div>

    <div class="card">
      <h2>Security &amp; App PIN Lock (सुरक्षा)</h2>
      <p style="font-size:13px;color:var(--muted);margin-top:0;">
        Protect KhataBill Desktop with a 4-digit PIN (PBKDF2 salted hash + 5-attempt brute-force lockout).
      </p>
      <div class="form-grid">
        <div class="field"><label>${sec.pinEnabled ? 'New 4-Digit PIN' : 'Set 4-Digit App PIN'}</label><input type="password" inputmode="numeric" maxlength="4" id="secNewPin" placeholder="4 digits" /></div>
        <div class="field"><label>Confirm 4-Digit PIN</label><input type="password" inputmode="numeric" maxlength="4" id="secConfirmPin" placeholder="Repeat 4 digits" /></div>
      </div>
      <div style="margin-top:12px;display:flex;gap:10px;flex-wrap:wrap;">
        <button class="btn btn-primary" id="savePinBtn">${sec.pinEnabled ? 'Update App PIN' : '🔒 Enable App PIN Lock'}</button>
        ${sec.pinEnabled ? '<button class="btn" id="lockNowBtn">Lock App Now</button><button class="btn btn-danger" id="disablePinBtn">Turn Off PIN Lock</button>' : ''}
      </div>
    </div>
  `;

  document.getElementById('saveBizBtn').addEventListener('click', async () => {
    appState.businessSettings = {
      ...appState.businessSettings,
      companyName: document.getElementById('bName').value.trim() || 'My Business',
      gstin: document.getElementById('bGstin').value.trim().toUpperCase(),
      mobile: document.getElementById('bMobile').value.trim(),
      state: document.getElementById('bState').value,
      address: document.getElementById('bAddr').value.trim(),
      bankName: document.getElementById('bBank').value.trim(),
      accountNo: document.getElementById('bAcc').value.trim(),
      ifscCode: document.getElementById('bIfsc').value.trim().toUpperCase(),
      invoicePrefix: document.getElementById('bPrefix').value.trim(),
      nextInvoiceNumber: Math.max(1, Number(document.getElementById('bNext').value) || 1001)
    };
    appState.latestInvoiceCounter = appState.businessSettings.nextInvoiceNumber;
    await persistState();
    showToast('Business profile saved!');
  });

  document.getElementById('savePinBtn').addEventListener('click', async () => {
    const p1 = document.getElementById('secNewPin').value.trim();
    const p2 = document.getElementById('secConfirmPin').value.trim();
    if (!/^\d{4}$/.test(p1)) return showToast('Enter a valid 4-digit numeric PIN');
    if (p1 !== p2) return showToast('PINs do not match');
    appState.security = {
      pinEnabled: true,
      pinHash: await hashPinPbkdf2(p1),
      failedAttempts: 0,
      lockoutUntil: 0
    };
    await persistState();
    showToast('App PIN Lock enabled!');
    render();
  });

  document.getElementById('lockNowBtn')?.addEventListener('click', () => openLockScreen());
  document.getElementById('disablePinBtn')?.addEventListener('click', async () => {
    appState.security = { pinEnabled: false, pinHash: '', failedAttempts: 0, lockoutUntil: 0 };
    await persistState();
    showToast('App PIN Lock turned off.');
    render();
  });
}

/* ---------- CA Quick Share Modal ---------- */

function openCaModal(report = computeMonthlyReport(reportMonthFilter)) {
  const summary = buildCaSummaryText(report);
  const modal = document.getElementById('caModal');
  const body = document.getElementById('caModalBody');
  body.innerHTML = `
    <pre style="background:var(--surface-alt);border:1px solid var(--border);border-radius:10px;padding:12px;font-size:12.5px;white-space:pre-wrap;margin-top:0;">${esc(summary)}</pre>
    <div style="display:flex;gap:8px;flex-wrap:wrap;">
      <button class="btn btn-emerald" id="caWaBtn">WhatsApp Web</button>
      <button class="btn btn-primary" id="caEmailBtn">Email CA</button>
      <button class="btn" id="caCopyBtn">Copy Summary</button>
      <button class="btn" id="caCsvBtn">Save CA Excel/CSV</button>
      <button class="btn" id="caTallyBtn">Save Tally XML</button>
    </div>
  `;
  modal.classList.add('open');

  document.getElementById('caCopyBtn').addEventListener('click', async () => {
    await navigator.clipboard.writeText(summary);
    showToast('CA Summary copied to clipboard!');
  });
  document.getElementById('caWaBtn').addEventListener('click', () => {
    const url = 'https://wa.me/?text=' + encodeURIComponent(summary);
    if (hasElectron) window.khatabillDesktop.openExternal(url);
    else window.open(url, '_blank', 'noopener');
  });
  document.getElementById('caEmailBtn').addEventListener('click', () => {
    const subj = `CA Monthly Summary - ${appState.businessSettings.companyName || 'My Business'} (${report.periodLabel})`;
    const url = `mailto:?subject=${encodeURIComponent(subj)}&body=${encodeURIComponent(summary.replace(/\*/g, ''))}`;
    if (hasElectron) window.khatabillDesktop.openExternal(url);
    else window.location.href = url;
  });
  document.getElementById('caCsvBtn').addEventListener('click', () =>
    saveTextDownload(`KhataBill_CA_Pack_${report.periodLabel}.csv`, buildCaCsvPack(report), [{ name: 'CSV / Excel', extensions: ['csv'] }])
  );
  document.getElementById('caTallyBtn').addEventListener('click', () =>
    saveTextDownload(`KhataBill_Tally_${report.periodLabel}.xml`, buildTallyXml(report), [{ name: 'Tally XML', extensions: ['xml'] }])
  );
}

/* ---------- Lock Screen Controller ---------- */

function openLockScreen() {
  document.getElementById('lockOverlay').classList.add('open');
  const inp = document.getElementById('lockPinInput');
  inp.value = '';
  inp.focus();
}

async function handleUnlockAttempt() {
  const sec = appState.security;
  const errEl = document.getElementById('lockError');
  const now = Date.now();
  if (sec.lockoutUntil > now) {
    const left = Math.ceil((sec.lockoutUntil - now) / 1000);
    errEl.textContent = `Too many wrong attempts. Wait ${left}s.`;
    return;
  }
  const pin = document.getElementById('lockPinInput').value.trim();
  if (!/^\d{4}$/.test(pin)) {
    errEl.textContent = 'Enter your 4-digit PIN.';
    return;
  }
  const ok = await verifyPinPbkdf2(pin, sec.pinHash);
  if (ok) {
    sec.failedAttempts = 0;
    sec.lockoutUntil = 0;
    await persistState();
    errEl.textContent = '';
    document.getElementById('lockOverlay').classList.remove('open');
  } else {
    sec.failedAttempts = (sec.failedAttempts || 0) + 1;
    if (sec.failedAttempts >= 5) {
      sec.failedAttempts = 0;
      sec.lockoutUntil = now + 30000;
      errEl.textContent = 'Too many wrong attempts. Locked for 30 seconds.';
    } else {
      errEl.textContent = `Wrong PIN. ${5 - sec.failedAttempts} attempt(s) left.`;
    }
    document.getElementById('lockPinInput').value = '';
    await persistState();
  }
}

/* ---------- Boot ---------- */

document.addEventListener('DOMContentLoaded', async () => {
  await loadState();

  document.querySelectorAll('.nav-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      currentTab = btn.dataset.tab;
      render();
    });
  });

  document.getElementById('topNewBillBtn').addEventListener('click', () => { currentTab = 'newBill'; render(); });
  document.getElementById('topCaBtn').addEventListener('click', () => openCaModal());
  document.getElementById('quickCaBtn').addEventListener('click', () => openCaModal());
  document.getElementById('quickExportBtn').addEventListener('click', () => exportBackupJson());
  document.getElementById('quickImportBtn').addEventListener('click', () => importBackupJson());
  document.getElementById('closeCaModalBtn').addEventListener('click', () => document.getElementById('caModal').classList.remove('open'));
  document.getElementById('unlockPinBtn').addEventListener('click', () => handleUnlockAttempt());
  document.getElementById('lockPinInput').addEventListener('keydown', (e) => {
    if (e.key === 'Enter') handleUnlockAttempt();
  });

  render();
  if (appState.security && appState.security.pinEnabled && appState.security.pinHash) {
    openLockScreen();
  }
});
