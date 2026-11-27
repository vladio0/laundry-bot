"use strict";

const tg = window.Telegram?.WebApp;
const $ = (sel) => document.querySelector(sel);

/**
 * Where the API lives. Served by the bot itself -> same origin. Hosted on GitHub Pages -> the bot
 * passes its current tunnel address as ?api=..., accepted only for known tunnel hosts so a crafted
 * link cannot send the Telegram signature anywhere else.
 */
const API_BASE = (() => {
    const param = new URLSearchParams(location.search).get("api");
    if (!param) return "";
    try {
        const u = new URL(param);
        const trusted = [".ngrok-free.dev", ".ngrok-free.app", ".ngrok.app", ".ngrok.dev", ".trycloudflare.com"];
        if (u.protocol === "https:" && trusted.some((s) => u.hostname.endsWith(s))) {
            return u.origin;
        }
    } catch (_) { /* malformed */ }
    return null;
})();

const state = {
    me: null,
    week: [],
    selectedDate: null,
};

// ------------------------------------------------------------------ helpers

function esc(s) {
    return String(s ?? "").replace(/[&<>"']/g, (c) => ({
        "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
    }[c]));
}

const DOW = ["нд", "пн", "вт", "ср", "чт", "пт", "сб"];
const MONTHS = ["січня", "лютого", "березня", "квітня", "травня", "червня",
    "липня", "серпня", "вересня", "жовтня", "листопада", "грудня"];

function parseDate(iso) {
    const [y, m, d] = iso.split("-").map(Number);
    return new Date(y, m - 1, d);
}

function shortDate(iso) {
    const d = parseDate(iso);
    return `${DOW[d.getDay()]}, ${String(d.getDate()).padStart(2, "0")}.${String(d.getMonth() + 1).padStart(2, "0")}`;
}

function longDate(iso) {
    const d = parseDate(iso);
    const today = new Date();
    const tomorrow = new Date(today.getFullYear(), today.getMonth(), today.getDate() + 1);
    const prefix = d.toDateString() === today.toDateString() ? "Сьогодні, "
        : d.toDateString() === tomorrow.toDateString() ? "Завтра, " : "";
    return `${prefix}${d.getDate()} ${MONTHS[d.getMonth()]}`;
}

function haptic(type) {
    try { tg?.HapticFeedback?.notificationOccurred(type); } catch (_) { /* not in Telegram */ }
}

// Telegram allows one popup at a time and throws if another is open, so extra alerts are dropped.
let popupOpen = false;

function alertMsg(text) {
    if (popupOpen) return Promise.resolve();
    return new Promise((resolve) => {
        if (!tg?.showAlert) { alert(text); resolve(); return; }
        popupOpen = true;
        try {
            tg.showAlert(text, () => { popupOpen = false; resolve(); });
        } catch (_) {
            popupOpen = false;
            resolve();
        }
    });
}

function confirmMsg(text) {
    if (popupOpen) return Promise.resolve(false);
    return new Promise((resolve) => {
        if (!tg?.showConfirm) { resolve(confirm(text)); return; }
        popupOpen = true;
        try {
            tg.showConfirm(text, (ok) => { popupOpen = false; resolve(ok); });
        } catch (_) {
            popupOpen = false;
            resolve(false);
        }
    });
}

async function api(path, options = {}) {
    let res;
    try {
        res = await fetch(`${API_BASE ? API_BASE + "/" : ""}api${path}`, {
            ...options,
            headers: {
                "Content-Type": "application/json",
                Authorization: `tma ${tg?.initData ?? ""}`,
                // Skips ngrok's browser warning page for API calls.
                "ngrok-skip-browser-warning": "1",
            },
            body: options.body ? JSON.stringify(options.body) : undefined,
        });
    } catch (_) {
        throw new Error("Сервер пральні зараз вимкнений. Спробуй трохи пізніше.");
    }
    if (res.status === 502 || res.status === 503 || res.status === 504
        || (res.status === 404 && API_BASE && !res.headers.get("content-type")?.includes("json"))) {
        throw new Error("Сервер пральні зараз вимкнений. Спробуй трохи пізніше.");
    }
    if (!res.ok) {
        let message = "Щось пішло не так. Спробуй ще раз.";
        try { message = (await res.json()).error || message; } catch (_) { /* empty body */ }
        const err = new Error(message);
        err.status = res.status;
        throw err;
    }
    const text = await res.text();
    return text ? JSON.parse(text) : null;
}

async function run(action) {
    try {
        await action();
    } catch (e) {
        haptic("error");
        await alertMsg(e.message);
    }
}

// --------------------------------------------------------------------- tabs

function showTab(name) {
    document.querySelectorAll("#tabs button").forEach((b) => b.classList.toggle("active", b.dataset.tab === name));
    ["book", "my", "admin"].forEach((t) => ($(`#tab-${t}`).hidden = t !== name));
    if (name === "book") run(loadWeek);
    if (name === "my") run(loadMy);
    if (name === "admin") loadAdmin();
}

$("#tabs").addEventListener("click", (e) => {
    const tab = e.target.closest("button")?.dataset.tab;
    if (tab) showTab(tab);
});

// ------------------------------------------------------------------ booking

async function loadWeek() {
    state.week = await api("/week");
    if (!state.selectedDate || !state.week.some((d) => d.date === state.selectedDate)) {
        state.selectedDate = (state.week.find((d) => d.freeCount > 0) ?? state.week[0])?.date;
    }
    renderDays();
    renderSlots();
}

function renderDays() {
    $("#days").innerHTML = state.week.map((d) => {
        const date = parseDate(d.date);
        return `<button class="day ${d.weekend ? "weekend" : ""} ${d.date === state.selectedDate ? "active" : ""}"
                        data-date="${d.date}">
                    <div class="dow">${DOW[date.getDay()]}</div>
                    <div class="num">${date.getDate()}</div>
                    <div class="free ${d.freeCount ? "" : "none"}">${d.freeCount ? `${d.freeCount} вільн.` : "повно"}</div>
                </button>`;
    }).join("");
}

function renderSlots() {
    const day = state.week.find((d) => d.date === state.selectedDate);
    if (!day) return;
    $("#dayTitle").textContent = `${longDate(day.date)} · ${day.weekend ? "вихідний" : "будній"}`;
    $("#slots").innerHTML = day.slots.map((s) => {
        const pending = s.state === "MINE" && s.status === "PENDING_PAYMENT" ? "pending" : "";
        const disabled = ["TAKEN", "BLOCKED", "PAST"].includes(s.state) ? "disabled" : "";
        return `<button class="slot ${s.state} ${pending}" data-hour="${s.hour}" data-state="${s.state}" ${disabled}>
                    ${esc(s.label)}</button>`;
    }).join("");
}

$("#days").addEventListener("click", (e) => {
    const date = e.target.closest(".day")?.dataset.date;
    if (!date) return;
    state.selectedDate = date;
    renderDays();
    renderSlots();
});

$("#slots").addEventListener("click", (e) => {
    const btn = e.target.closest(".slot");
    if (!btn || btn.disabled) return;
    const hour = Number(btn.dataset.hour);
    if (btn.dataset.state === "MINE") {
        showTab("my");
        return;
    }
    run(async () => {
        const label = `${shortDate(state.selectedDate)} о ${String(hour).padStart(2, "0")}:00`;
        if (!(await confirmMsg(`Записатися на ${label} за ${state.me.priceUah} грн?`))) return;
        const booking = await api("/bookings", { method: "POST", body: { date: state.selectedDate, hour } });
        haptic("success");
        showPaymentSheet(booking);
        await loadWeek();
    });
});

// ------------------------------------------------------------------ payment

function showPaymentSheet(b) {
    const jar = state.me.jarUrl;
    const until = b.payBefore ? new Date(b.payBefore).toLocaleTimeString("uk-UA", { hour: "2-digit", minute: "2-digit" }) : null;
    $("#sheetBody").innerHTML = `
        <h2>${b.status === "PAID" ? "✅ Оплачено" : "Майже готово!"}</h2>
        <p class="muted">${esc(shortDate(b.date))} · ${esc(b.timeRange)}</p>
        ${b.status === "PAID" ? "<p>Чекаємо тебе 🧺</p>" : `
            <p>Оплати <b>${b.priceUah} грн</b>${jar ? " на банку Monobank" : ""}.
               ${jar ? "У коментарі до платежу вкажи цей код:" : "Код твого запису:"}</p>
            <div class="code" id="payCode">${esc(b.paymentCode)}</div>
            <ol class="muted">
                ${jar ? "<li>Натисни «Скопіювати код»</li><li>Відкрий банку і встав код у коментар</li>"
                      : "<li>Передай оплату адміністратору</li>"}
                <li>Бот напише, щойно оплату буде отримано</li>
            </ol>
            ${until ? `<p class="muted">⏳ Без оплати бронь зніметься о ${until}</p>` : ""}
            <div class="actions">
                <button class="btn" id="copyCode">Скопіювати код</button>
                ${jar ? `<button class="btn primary" id="openJar">Оплатити</button>` : ""}
            </div>`}
        <div class="actions"><button class="btn" id="closeSheet">Готово</button></div>`;
    $("#sheet").hidden = false;
    $("#copyCode")?.addEventListener("click", async () => {
        try {
            await navigator.clipboard.writeText(b.paymentCode);
            haptic("success");
            $("#copyCode").textContent = "Скопійовано ✓";
        } catch (_) {
            alertMsg(`Код: ${b.paymentCode}`);
        }
    });
    $("#openJar")?.addEventListener("click", () => (tg?.openLink ? tg.openLink(jar) : window.open(jar, "_blank")));
    $("#closeSheet").addEventListener("click", closeSheet);
}

function closeSheet() {
    $("#sheet").hidden = true;
}

$("#sheet").addEventListener("click", (e) => { if (e.target.id === "sheet") closeSheet(); });

// --------------------------------------------------------------- my bookings

async function loadMy() {
    const list = await api("/bookings");
    if (!list.length) {
        $("#myList").innerHTML = `<div class="empty">У тебе немає активних записів<br><br>
            <button class="btn primary" data-goto="book">Записатися</button></div>`;
        return;
    }
    $("#myList").innerHTML = list.map((b) => `
        <div class="card">
            <div class="row">
                <div><h3>${esc(shortDate(b.date))}</h3><div class="muted">${esc(b.timeRange)}</div></div>
                <span class="badge ${b.status}">${b.status === "PAID" ? "оплачено" : "очікує оплату"}</span>
            </div>
            <div class="actions">
                ${b.status === "PENDING_PAYMENT" ? `<button class="btn primary" data-pay="${b.id}">Оплатити</button>` : ""}
                <button class="btn danger" data-cancel="${b.id}">Скасувати</button>
            </div>
        </div>`).join("");
    $("#myList").onclick = (e) => {
        const pay = e.target.closest("[data-pay]")?.dataset.pay;
        const cancel = e.target.closest("[data-cancel]")?.dataset.cancel;
        if (pay) showPaymentSheet(list.find((b) => String(b.id) === pay));
        if (cancel) {
            run(async () => {
                const b = list.find((x) => String(x.id) === cancel);
                const extra = b.status === "PAID" ? "\nАдміністратор отримає сповіщення про повернення коштів." : "";
                if (!(await confirmMsg(`Скасувати запис ${shortDate(b.date)} ${b.timeRange}?${extra}`))) return;
                await api(`/bookings/${cancel}`, { method: "DELETE" });
                haptic("success");
                loadMy();
            });
        }
    };
}

document.addEventListener("click", (e) => {
    const goto = e.target.closest("[data-goto]")?.dataset.goto;
    if (goto) showTab(goto);
});

// -------------------------------------------------------------------- admin

let adminSeg = "bookings";

$("#adminSeg").addEventListener("click", (e) => {
    const seg = e.target.closest("button")?.dataset.seg;
    if (!seg) return;
    adminSeg = seg;
    document.querySelectorAll("#adminSeg button").forEach((b) => b.classList.toggle("active", b.dataset.seg === seg));
    ["bookings", "blocks", "users"].forEach((s) => ($(`#seg-${s}`).hidden = s !== seg));
    loadAdmin();
});

function loadAdmin() {
    run(async () => {
        if (adminSeg === "bookings") await loadAdminBookings();
        if (adminSeg === "blocks") await loadBlocks();
        if (adminSeg === "users") await loadUsers();
    });
}

async function loadAdminBookings() {
    const list = await api("/admin/bookings");
    const el = $("#seg-bookings");
    if (!list.length) {
        el.innerHTML = `<div class="empty">Записів на найближчий тиждень немає</div>`;
        return;
    }
    const paid = list.filter((b) => b.status === "PAID").length;
    let html = `<p class="muted">Усього: ${list.length} · оплачено: ${paid} · очікує: ${list.length - paid}
                · ${paid * state.me.priceUah} грн</p>`;
    let lastDate = null;
    for (const b of list) {
        if (b.date !== lastDate) {
            html += `<div class="group-title">${esc(longDate(b.date))}</div>`;
            lastDate = b.date;
        }
        html += `
            <div class="card">
                <div class="row">
                    <div><h3>${esc(b.timeRange)}</h3>
                        <div class="muted">${esc(b.userName)} · <code>${esc(b.paymentCode)}</code></div></div>
                    <span class="badge ${b.status}">${b.status === "PAID" ? "оплачено" : "очікує"}</span>
                </div>
                <div class="actions">
                    ${b.status === "PENDING_PAYMENT" ? `<button class="btn primary" data-paid="${b.id}">Оплачено</button>` : ""}
                    <button class="btn danger" data-acancel="${b.id}">Скасувати</button>
                    ${b.userBanned || b.telegramId === state.me.telegramId ? ""
                        : `<button class="btn danger" data-ban="${b.telegramId}">Заблокувати</button>`}
                </div>
            </div>`;
    }
    el.innerHTML = html;
    el.onclick = (e) => {
        const t = e.target.closest("button");
        if (!t) return;
        run(async () => {
            if (t.dataset.paid) {
                await api(`/admin/bookings/${t.dataset.paid}/paid`, { method: "POST" });
            } else if (t.dataset.acancel) {
                if (!(await confirmMsg("Скасувати цей запис? Користувач отримає сповіщення."))) return;
                await api(`/admin/bookings/${t.dataset.acancel}`, { method: "DELETE" });
            } else if (t.dataset.ban) {
                if (!(await confirmMsg("Заблокувати користувача? Він не зможе записуватися."))) return;
                await api(`/admin/users/${t.dataset.ban}/ban`, { method: "POST" });
            } else {
                return;
            }
            haptic("success");
            await loadAdminBookings();
        });
    };
}

function initBlockForm() {
    const hours = Array.from({ length: 24 }, (_, h) => h).filter((h) => h >= 8);
    $("#blockHour").innerHTML = `<option value="">Весь день</option>`
        + hours.map((h) => `<option value="${h}">${String(h).padStart(2, "0")}:00</option>`).join("");
    const today = new Date();
    $("#blockForm").date.value = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, "0")}-${String(today.getDate()).padStart(2, "0")}`;
    $("#blockForm").addEventListener("submit", (e) => {
        e.preventDefault();
        const f = e.target;
        run(async () => {
            await api("/admin/blocks", {
                method: "POST",
                body: { date: f.date.value, hour: f.hour.value === "" ? null : Number(f.hour.value), reason: f.reason.value },
            });
            haptic("success");
            f.reason.value = "";
            await loadBlocks();
        });
    });
}

async function loadBlocks() {
    const list = await api("/admin/blocks");
    const el = $("#blockList");
    el.innerHTML = list.length ? list.map((b) => `
        <div class="card row">
            <div><h3>${esc(shortDate(b.date))} · ${b.hour == null ? "весь день" : `${String(b.hour).padStart(2, "0")}:00`}</h3>
                <div class="muted">${esc(b.reason || "без причини")}</div></div>
            <button class="btn" data-unblock="${b.id}">Відкрити</button>
        </div>`).join("") : `<div class="empty">Нічого не закрито</div>`;
    el.onclick = (e) => {
        const id = e.target.closest("[data-unblock]")?.dataset.unblock;
        if (id) run(async () => { await api(`/admin/blocks/${id}`, { method: "DELETE" }); await loadBlocks(); });
    };
}

async function loadUsers() {
    const list = await api("/admin/users");
    const el = $("#seg-users");
    el.innerHTML = list.map((u) => `
        <div class="card row">
            <div><h3>${u.banned ? "🚫 " : ""}${esc(u.firstName || "без імені")}</h3>
                <div class="muted">${u.username ? "@" + esc(u.username) + " · " : ""}${u.telegramId}</div></div>
            ${u.telegramId === state.me.telegramId ? ""
                : `<button class="btn ${u.banned ? "" : "danger"}" data-toggle="${u.telegramId}" data-banned="${u.banned}">
                    ${u.banned ? "Розблокувати" : "Заблокувати"}</button>`}
        </div>`).join("");
    el.onclick = (e) => {
        const t = e.target.closest("[data-toggle]");
        if (!t) return;
        run(async () => {
            await api(`/admin/users/${t.dataset.toggle}/ban`, { method: t.dataset.banned === "true" ? "DELETE" : "POST" });
            await loadUsers();
        });
    };
}

// --------------------------------------------------------------------- init

async function init() {
    tg?.ready();
    tg?.expand();
    if (API_BASE === null) {
        $("#fatal").hidden = false;
        $("#fatal").textContent = "Невідома адреса сервера. Відкрий застосунок кнопкою в боті.";
        document.querySelectorAll("section, #tabs").forEach((el) => (el.hidden = true));
        return;
    }
    if (!tg?.initData) {
        $("#fatal").hidden = false;
        $("#fatal").innerHTML = "Відкрий цю сторінку через Telegram-бота <b>@laundry_room_706_bot</b>.";
        document.querySelectorAll("section, #tabs").forEach((el) => (el.hidden = true));
        return;
    }
    try {
        state.me = await api("/me");
    } catch (e) {
        $("#fatal").hidden = false;
        $("#fatal").textContent = e.message;
        return;
    }
    $("#price").textContent = `${state.me.priceUah} грн / год`;
    $("#hours").textContent = `Будні ${state.me.weekdayHours} · Вихідні ${state.me.weekendHours}`;
    if (state.me.banned) {
        $("#fatal").hidden = false;
        $("#fatal").textContent = "Твій акаунт заблоковано адміністратором.";
    }
    if (state.me.admin) {
        $("#adminTab").hidden = false;
        initBlockForm();
    }
    showTab(state.me.admin && location.hash === "#admin" ? "admin" : "book");
}

init();
