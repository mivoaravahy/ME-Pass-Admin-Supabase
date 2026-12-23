/*
 * Discussion amis : bulles des membres et messages privés (Supabase).
 * Nécessite supabase_discussion.sql. Chargé après sync.js, qui fournit la connexion (window.__sbSession).
 * Les messages ne sont pas gardés sur le téléphone : ils sont lus en ligne.
 */
(function () {
  "use strict";

  var L = {
    en: { t: "Friends chat", off: "The chat needs an online account. It is not available in guest mode.", wait: "Connecting…",
      sql: "The chat is not activated yet: run supabase_discussion.sql in Supabase.", net: "No connection. Retrying…",
      pick: "Choose the name your friends will see.", name: "Your name (2 to 24 characters)", ok: "Continue", taken: "This name is already taken.", bad: "2 to 24 characters.",
      none: "No other member yet. They appear here after opening this screen once.", rename: "Change name", photo: "Change profile photo", nosql: "Run photo_profil.sql in Supabase first.", saved: "Photo updated", back: "Back", badimg: "This image cannot be read.", more: "Options",
      empty: "No message yet. Say hello!", ph: "Write a message", send: "Send", fail: "Not sent. Check your connection.", del: "Delete this message?", cancel: "Cancel" },
    mg: { t: "Resaka namana", off: "Mila kaonty an-tserasera ny resaka. Tsy misy izany amin'ny mode invité.", wait: "Mampifandray…",
      sql: "Mbola tsy velona ny resaka : alefaso ao amin'ny Supabase ny supabase_discussion.sql.", net: "Tsy misy connexion. Andramana indray…",
      pick: "Safidio ny anarana ho hitan'ny namanao.", name: "Anaranao (litera 2 hatramin'ny 24)", ok: "Tohizo", taken: "Efa misy mampiasa io anarana io.", bad: "Litera 2 hatramin'ny 24.",
      none: "Mbola tsy misy mpikambana hafa. Hiseho eto izy rehefa nanokatra ity pejy ity.", rename: "Ovay ny anarana", photo: "Ovay ny sary", nosql: "Alefaso aloha ao amin'ny Supabase ny photo_profil.sql.", saved: "Voaova ny sary", back: "Hiverina", badimg: "Tsy voavaky io sary io.", more: "Safidy",
      empty: "Mbola tsy misy hafatra. Miarahaba azy!", ph: "Soraty ny hafatra", send: "Alefaso", fail: "Tsy lasa. Jereo ny connexion.", del: "Fafana ity hafatra ity?", cancel: "Aoka ihany" },
    fr: { t: "Discussion amis", off: "La discussion demande un compte en ligne. Elle n'est pas disponible en mode invité.", wait: "Connexion…",
      sql: "La discussion n'est pas encore activée : exécutez supabase_discussion.sql dans Supabase.", net: "Pas de connexion. Nouvel essai…",
      pick: "Choisissez le nom que vos amis verront.", name: "Votre nom (2 à 24 caractères)", ok: "Continuer", taken: "Ce nom est déjà pris.", bad: "2 à 24 caractères.",
      none: "Aucun autre membre pour l'instant. Ils apparaissent ici après avoir ouvert cet écran une fois.", rename: "Modifier le nom", photo: "Modifier la photo de profil", nosql: "Exécutez d'abord photo_profil.sql dans Supabase.", saved: "Photo modifiée", back: "Retour", badimg: "Image illisible.", more: "Options",
      empty: "Aucun message. Dites bonjour !", ph: "Écrire un message", send: "Envoyer", fail: "Non envoyé. Vérifiez la connexion.", del: "Supprimer ce message ?", cancel: "Annuler" }
  };
  function T(k) { var lg = typeof prefs === "object" && prefs ? prefs.lg : "fr"; return (L[lg] || L.fr)[k]; }

  // état de l'écran (remis à zéro si le compte change)
  var S;
  function fresh(uid) { return { uid: uid, loaded: false, error: "", me: null, members: [], msgs: [], peer: null, draft: "", editing: false, busy: false, channel: null, sig: "", photos: {}, noPhoto: false }; }
  S = fresh(null);
  var timer = null, loading = false, again = false;

  function session() { return window.__sbSession ? window.__sbSession() : null; }
  function visible() { return typeof view !== "undefined" && view === "chat" && current === null; }
  function seenKey() { return "chat.seen." + S.uid; }
  function seen() { try { return JSON.parse(localStorage.getItem(seenKey()) || "{}") || {}; } catch (e) { return {}; } }
  function markSeen() {
    if (!S.peer || document.hidden) return;
    var last = 0; S.msgs.forEach(function (m) { if (m.sender === S.peer && m.id > last) last = m.id; });
    var s = seen(); if (last > (s[S.peer] || 0)) { s[S.peer] = last; try { localStorage.setItem(seenKey(), JSON.stringify(s)); } catch (e) {} }
  }
  function errKind(e) {
    var c = String(e && e.code || ""), m = String(e && e.message || "");
    return /42P01|PGRST205/.test(c) || /does not exist|schema cache/i.test(m) ? "sql" : "net";
  }

  // ---------- données ----------
  async function load() {
    var ses = session(); if (!ses || ses.guest || !ses.uid) return;
    if (loading) { again = true; return; }
    loading = true;
    var st = S;
    try {
      var p = await ses.sb.from("chat_profiles").select("user_id,name,photo_at").order("name");
      st.noPhoto = false;
      if (p.error && (p.error.code === "42703" || /photo/.test(p.error.message || ""))) {   // colonnes photo pas encore créées
        st.noPhoto = true;
        p = await ses.sb.from("chat_profiles").select("user_id,name").order("name");
      }
      if (p.error) throw p.error;
      var need = p.data.filter(function (x) { return x.photo_at && (st.photos[x.user_id] || {}).at !== x.photo_at; }).map(function (x) { return x.user_id; });
      if (need.length) {
        var f = await ses.sb.from("chat_profiles").select("user_id,photo,photo_at").in("user_id", need);
        if (!f.error) f.data.forEach(function (x) { st.photos[x.user_id] = { at: x.photo_at, src: x.photo }; });
      }
      // les 500 derniers messages me concernant (la base ne renvoie que les miens)
      var m = await ses.sb.from("chat_messages").select("id,sender,recipient,body,created_at").order("id", { ascending: false }).limit(500);
      if (m.error) throw m.error;
      st.members = p.data.filter(function (x) { return x.user_id !== st.uid; });
      st.me = p.data.filter(function (x) { return x.user_id === st.uid; })[0] || null;
      st.msgs = m.data.slice().reverse();
      st.loaded = true; st.error = "";
    } catch (e) { st.error = errKind(e); }
    loading = false;
    if (st === S && visible()) paint();
    if (again) { again = false; load(); }
  }
  function start() {
    var ses = session(); if (!ses || ses.guest || !ses.uid) return;
    if (!S.channel) {
      S.channel = ses.sb.channel("chat_" + ses.uid)
        .on("postgres_changes", { event: "*", schema: "public", table: "chat_messages" }, function () { if (visible()) load(); })
        .subscribe();
    }
    if (!timer) timer = setInterval(function () {   // secours si le temps réel manque ; s'arrête en quittant l'écran
      if (!visible()) { stop(); return; }
      if (!document.hidden) load();
    }, 6000);
  }
  function stop() {
    clearInterval(timer); timer = null;
    var ses = session();
    if (S.channel && ses) { try { ses.sb.removeChannel(S.channel); } catch (e) {} }
    S.channel = null; S.sig = "";
  }
  async function saveName(name) {
    var ses = session(); if (!ses) return;
    name = name.trim().replace(/\s+/g, " ");
    var err = document.getElementById("chErr");
    if (name.length < 2 || name.length > 24) { if (err) err.textContent = T("bad"); return; }
    var r = await ses.sb.from("chat_profiles").upsert({ user_id: S.uid, name: name }, { onConflict: "user_id" });
    if (r.error) { if (err) err.textContent = r.error.code === "23505" ? T("taken") : T("fail"); return; }
    S.me = { user_id: S.uid, name: name }; S.editing = false; paint(true); load();
  }
  // photo 512x512 : l'image entière tient dans le rond, le tour est rempli par la même image assombrie
  function square(file) {
    return new Promise(function (ok, ko) {
      var url = URL.createObjectURL(file), img = new Image();
      img.onerror = function () { URL.revokeObjectURL(url); ko(); };
      img.onload = function () {
        var c = document.createElement("canvas"); c.width = c.height = 512;
        var g = c.getContext("2d"), w = img.naturalWidth, h = img.naturalHeight;
        var big = Math.max(512 / w, 512 / h), fit = 362 / Math.max(w, h);   // 362 = carré inscrit dans le rond
        if (w === h) fit = 362 / w;
        g.filter = "blur(18px)";
        g.drawImage(img, (512 - w * big) / 2, (512 - h * big) / 2, w * big, h * big);
        g.filter = "none"; g.fillStyle = "rgba(0,0,0,.35)"; g.fillRect(0, 0, 512, 512);
        g.drawImage(img, (512 - w * fit) / 2, (512 - h * fit) / 2, w * fit, h * fit);
        URL.revokeObjectURL(url);
        ok(c.toDataURL("image/jpeg", 0.85));
      };
      img.src = url;
    });
  }
  function pickPhoto() {
    if (S.noPhoto) { toast(T("nosql")); return; }
    var old = document.getElementById("chFile"); if (old) old.remove();
    var f = document.createElement("input"); f.type = "file"; f.accept = "image/*"; f.id = "chFile"; f.style.display = "none";
    f.onchange = async function () {
      var file = f.files && f.files[0], st = S, ses = session(); f.remove();
      if (!file || !ses) return;
      var src;
      try { src = await square(file); } catch (e) { toast(T("badimg")); return; }
      var at = new Date().toISOString(), r;
      try { r = await ses.sb.from("chat_profiles").update({ photo: src, photo_at: at }).eq("user_id", st.uid).select("user_id"); } catch (e) { r = { error: e }; }
      if (r.error || !r.data.length) { toast(T("fail")); return; }
      st.photos[st.uid] = { at: at, src: src }; toast(T("saved")); load();
    };
    document.body.appendChild(f); f.click();
  }
  async function send() {
    var ses = session(), body = S.draft.trim(), to = S.peer;
    if (!ses || !body || !to || S.busy) return;
    S.busy = true;
    var r;
    try { r = await ses.sb.from("chat_messages").insert({ sender: S.uid, recipient: to, body: body }); } catch (e) { r = { error: e }; }
    S.busy = false;
    if (r.error) { toast(T("fail")); return; }
    if (S.draft.trim() === body) { S.draft = ""; var i = document.getElementById("chIn"); if (i) i.value = ""; }
    load();
  }
  function remove(id) {   // fenêtre propre à la page : window.confirm ne s'affiche pas dans l'application Android
    var d = document.createElement("dialog");
    d.innerHTML = '<p>' + esc(T("del")) + '</p><div style="display:flex;gap:8px;justify-content:flex-end"><button type="button" class="chbtn">' + esc(T("cancel")) + '</button><button type="button" class="chbtn pri">OK</button></div>';
    document.body.appendChild(d);
    var btn = d.querySelectorAll("button");
    d.onclose = function () { d.remove(); };
    btn[0].onclick = function () { d.close(); };
    btn[1].onclick = async function () {
      d.close();
      var ses = session(); if (!ses) return;
      var r = await ses.sb.from("chat_messages").delete().eq("id", id);
      if (r.error) toast(T("fail")); else load();
    };
    d.showModal();
  }

  // ---------- affichage ----------
  var css = document.createElement("style");
  css.textContent =
    ".chgrid{display:grid;grid-template-columns:repeat(auto-fill,minmax(88px,1fr));gap:16px 8px;padding:8px 0}" +
    ".chm{position:relative;display:flex;flex-direction:column;align-items:center;gap:6px;background:none;border:0;padding:0;color:var(--ink);font:inherit;font-size:13px;min-width:0}" +
    ".chm span{max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}" +
    ".chav{flex:none;width:64px;height:64px;border-radius:50%;display:flex;align-items:center;justify-content:center;color:#fff;font-size:24px;font-weight:700;font-style:normal}" +
    ".chm b{position:absolute;top:0;right:12px;min-width:22px;height:22px;border-radius:11px;background:var(--bad);color:#fff;font-size:12px;line-height:22px;padding:0 5px;box-sizing:border-box}" +
    ".chhd{display:flex;align-items:center;gap:10px;margin-bottom:10px}.chhd .chav{width:40px;height:40px;font-size:17px}.chhd strong{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}" +
    ".chbtn{height:40px;padding:0 14px;border-radius:12px;border:1px solid var(--line);background:var(--card);color:var(--ink);font:inherit;font-weight:600}" +
    ".chbtn.pri{background:var(--acc);border-color:var(--acc);color:#fff}" +
    "body.chconv{overflow:hidden}body.chconv #chat{position:fixed;left:0;right:0;bottom:0;z-index:14;display:flex;flex-direction:column}" +
    "body.chconv .top{display:none}body.chconv .chhd{flex:none;margin:0;padding:34px 8px 10px;border-bottom:1px solid var(--line)}body.chconv #chat>.card{flex:none;margin:8px 16px}" +
    ".chlist{flex:1;min-height:0;overflow-y:auto;overscroll-behavior:contain;display:flex;flex-direction:column;gap:6px;padding:12px 16px}.chlist>*{flex:none}" +
    ".chdots{width:44px;height:44px;border:0;background:none;color:var(--ink);font-size:26px;font-weight:800;padding:0;flex:none}.chdw{margin-left:auto;position:relative;flex:none}.chdw,.chdw .chdots{height:44px}img.chav{object-fit:cover}" +
    ".chpop{position:absolute;right:0;top:100%;z-index:20;display:flex;flex-direction:column;gap:4px;padding:6px;background:var(--card);border:1px solid var(--line);border-radius:14px;white-space:nowrap;box-shadow:0 10px 28px rgba(0,0,0,.22)}.chpop .chbtn{border:0;text-align:left}" +
    ".chb{align-self:flex-start;max-width:80%;background:var(--card);border:1px solid var(--line);border-radius:16px 16px 16px 4px;padding:8px 12px;white-space:pre-wrap;overflow-wrap:anywhere}" +
    ".chb.mine{align-self:flex-end;background:var(--acc);border-color:var(--acc);color:#fff;border-radius:16px 16px 4px 16px}" +
    ".chb small{display:block;text-align:right;font-size:11px;opacity:.7}" +
    ".chbar{flex:none;display:flex;gap:8px;padding:8px 12px 10px;background:var(--bg);border-top:1px solid var(--line)}" +
    ".chin{flex:1;min-width:0;box-sizing:border-box;height:44px;padding:0 14px;border-radius:22px;border:1px solid var(--line);background:var(--fld);color:var(--ink);font:inherit;font-size:16px;-webkit-user-select:text;user-select:text}" +
    ".chbar .chbtn{height:44px;border-radius:22px}#chErr{min-height:18px;color:var(--bad);font-size:14px;margin:6px 0}";
  document.head.appendChild(css);

  function color(s) { var h = 0; for (var i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) % 360; return "hsl(" + h + ",55%,40%)"; }
  function avatar(m) {
    var ph = S.photos[m.user_id];
    if (ph && /^data:image\//.test(ph.src || "")) return '<img class="chav" alt="" src="' + esc(ph.src) + '">';
    return '<i class="chav" style="background:' + color(m.user_id) + '">' + esc(Array.from(m.name)[0].toUpperCase()) + "</i>";
  }
  function when(iso) {
    var d = new Date(iso), p = function (n) { return (n < 10 ? "0" : "") + n; };
    var day = d.toDateString() === new Date().toDateString() ? "" : p(d.getDate()) + "/" + p(d.getMonth() + 1) + " ";
    return day + p(d.getHours()) + ":" + p(d.getMinutes());
  }
  function card(text) { return '<div class="card note" style="text-align:center">' + esc(text) + "</div>"; }

  function body() {
    var ses = session();
    if (ses && ses.guest) return card(T("off"));
    if (!ses || !ses.uid) return card(T("wait"));
    if (!S.loaded) return card(T(S.error || "wait"));
    var top = S.error ? card(T(S.error)) : "";
    if (!S.me || S.editing) {
      return top + '<div class="card"><p style="margin-top:0">' + esc(T("pick")) + '</p><form id="chName"><input class="chin" id="chNm" style="width:100%" maxlength="24" autocomplete="off" placeholder="' + esc(T("name")) + '" value="' + esc(S.me ? S.me.name : "") + '">' +
        '<div id="chErr"></div><button class="chbtn pri" type="submit">' + esc(T("ok")) + "</button>" + (S.me ? ' <button class="chbtn" type="button" id="chNo">' + esc(T("cancel")) + "</button>" : "") + "</form></div>";
    }
    var peer = S.members.filter(function (x) { return x.user_id === S.peer; })[0];
    if (!peer) {
      S.peer = null;
      var s = seen(), last = {}, unread = {};
      S.msgs.forEach(function (m) {
        var o = m.sender === S.uid ? m.recipient : m.sender;
        last[o] = m.id;
        if (m.sender !== S.uid && m.id > (s[o] || 0)) unread[o] = (unread[o] || 0) + 1;
      });
      var list = S.members.slice().sort(function (a, b) { return (last[b.user_id] || 0) - (last[a.user_id] || 0) || a.name.localeCompare(b.name); });
      return top +
        (list.length ? '<div class="chgrid">' + list.map(function (m) {
          return '<button type="button" class="chm" data-chp="' + esc(m.user_id) + '">' + avatar(m) + "<span>" + esc(m.name) + "</span>" + (unread[m.user_id] ? "<b>" + unread[m.user_id] + "</b>" : "") + "</button>";
        }).join("") + "</div>" : card(T("none")));
    }
    var mine = S.msgs.filter(function (m) { return (m.sender === S.uid && m.recipient === peer.user_id) || (m.sender === peer.user_id && m.recipient === S.uid); });
    return top + '<div class="chhd"><button type="button" class="chdots" id="chBk" aria-label="' + esc(T("back")) + '">‹</button>' + avatar(peer) + "<strong>" + esc(peer.name) + '</strong><span class="chdw"></span></div>' +
      '<div class="chlist">' + (mine.length ? mine.map(function (m) {
        var me = m.sender === S.uid;
        return '<div class="chb' + (me ? " mine" : "") + '"' + (me ? ' data-chd="' + Number(m.id) + '"' : "") + ">" + esc(m.body) + "<small>" + when(m.created_at) + "</small></div>";
      }).join("") : card(T("empty"))) + "</div>" +
      '<form class="chbar" id="chForm"><input class="chin" id="chIn" maxlength="2000" autocomplete="off" placeholder="' + esc(T("ph")) + '"><button class="chbtn pri" type="submit">' + esc(T("send")) + "</button></form>";
  }

  // redessine seulement la zone de discussion, et seulement si elle a changé (le clavier reste ouvert)
  function paint(force) {
    var box = document.getElementById("chat"); if (!box) return;
    var html = body();
    if (!force && html === S.sig && box.firstChild) return;
    // saisie du nom en cours : on ne l'efface pas avec un rafraîchissement
    if (!force && document.activeElement && document.activeElement.id === "chNm") return;
    var had = document.activeElement && document.activeElement.id === "chIn";
    var oldList = box.querySelector(".chlist"), count = oldList ? oldList.querySelectorAll(".chb").length : -1;
    var pos = oldList ? oldList.scrollTop : 0;
    var atEnd = !oldList || oldList.scrollHeight - pos - oldList.clientHeight < 80;
    var oldIn = box.querySelector("#chForm");
    var tmp = document.createElement("div"); tmp.innerHTML = html;
    if (!force && had && oldIn && tmp.querySelector("#chForm")) {   // on garde le champ de saisie tel quel
      Array.prototype.slice.call(box.childNodes).forEach(function (n) { if (n !== oldIn) box.removeChild(n); });
      Array.prototype.slice.call(tmp.childNodes).forEach(function (n) { if (n.id !== "chForm") box.insertBefore(n, oldIn); });
    } else {
      box.innerHTML = html;
      var i = box.querySelector("#chIn"); if (i) { i.value = S.draft; if (had) i.focus(); }
    }
    S.sig = html;
    bind(box);
    layout(box);
    var l = box.querySelector(".chlist");
    if (l) l.scrollTop = count < 0 || (atEnd && l.querySelectorAll(".chb").length >= count) ? l.scrollHeight : pos;
    markSeen();
    if (window.__chatPoll) window.__chatPoll();
  }
  // en conversation : en-tête et profil fixes, seuls les messages défilent
  function layout(box) {
    var conv = !!box.querySelector("#chForm");
    document.body.classList.toggle("chconv", conv);
    if (conv) window.scrollTo(0, 0);
    box.style.top = conv ? "0px" : "";
    dots();
  }
  function dots() {   // menu ⋮ : dans la barre du haut (liste) et dans l'en-tête de la discussion
    [document.getElementById("chTop"), document.querySelector("#chat .chdw")].forEach(function (h) {
      if (!h) return;
      if (!S.loaded || !S.me || S.editing) { h.innerHTML = ""; return; }
      if (h.firstChild) return;
      h.innerHTML = '<button type="button" class="chdots" aria-label="' + esc(T("more")) + '">⋮</button>';
      h.firstChild.onclick = function (ev) {
        ev.stopPropagation();
        if (closePop()) return;
        var p = document.createElement("div"); p.className = "chpop";
        function item(label, run) {
          var x = document.createElement("button"); x.type = "button"; x.className = "chbtn"; x.textContent = label;
          x.onclick = function (e) { e.stopPropagation(); closePop(); run(); };
          p.appendChild(x);
        }
        item(T("photo"), pickPhoto);
        item(T("rename"), function () { S.editing = true; paint(true); var i = document.getElementById("chNm"); if (i) i.focus(); });
        h.appendChild(p);
      };
    });
  }
  function closePop() { var p = document.querySelector(".chpop"); if (p) p.remove(); return !!p; }
  document.addEventListener("click", closePop);
  window.addEventListener("resize", function () {   // clavier affiché ou masqué : on reste sur les derniers messages
    var box = document.getElementById("chat"), l = box && box.querySelector(".chlist");
    if (!l) return;
    layout(box); l.scrollTop = l.scrollHeight;
  });
  function bind(box) {
    box.querySelectorAll("[data-chp]").forEach(function (b) { b.onclick = function () { S.peer = b.dataset.chp; S.draft = ""; paint(true); }; });
    box.querySelectorAll("[data-chd]").forEach(function (b) { b.onclick = function () { remove(Number(b.dataset.chd)); }; });
    var k = box.querySelector("#chBk"); if (k) k.onclick = function () { api.back(); };
    var x = box.querySelector("#chNo"); if (x) x.onclick = function () { api.back(); };
    var f = box.querySelector("#chName"); if (f) f.onsubmit = function (ev) { ev.preventDefault(); saveName(box.querySelector("#chNm").value); };
    var i = box.querySelector("#chIn"); if (i) i.oninput = function () { S.draft = i.value; };
    var s = box.querySelector("#chForm"); if (s) s.onsubmit = function (ev) { ev.preventDefault(); send(); };
    var b = box.querySelector("#chForm button"); if (b) b.onpointerdown = function (ev) { ev.preventDefault(); };   // ne ferme pas le clavier
  }

  var api = window.__chat = {
    title: function () { return T("t"); },
    render: function () {   // appelé par index.html après avoir posé <div id="chat">
      var ses = session(), uid = ses && ses.uid || null;
      if (uid !== S.uid) { stop(); S = fresh(uid); }
      paint(true); start(); load();
    },
    back: function () {   // bouton Retour du téléphone : conversation ou changement de nom -> liste des membres
      if (closePop()) return true;
      if (S.editing) { S.editing = false; paint(true); return true; }
      if (S.peer) { S.peer = null; S.draft = ""; window.scrollTo(0, 0); paint(true); return true; }
      return false;
    }
  };

  // ---------- repères rouges : messages non lus et nouveaux Tononkalo ----------
  (function () {
    var nMsg = 0, asking = false;
    var TSEEN = "notif.tono.seen";
    function list(k) { try { var a = JSON.parse(localStorage.getItem(k) || "[]"); return Array.isArray(a) ? a : []; } catch (e) { return []; } }
    function titles() {
      return list("tono_added").concat(list("tono_shared")).map(function (p) { return String(p && p.titre || "").trim().toLowerCase(); })
        .filter(function (t, i, a) { return t && a.indexOf(t) === i; });
    }
    function newTonos() {
      // la liste de départ n'est fixée qu'après la première lecture en ligne des poèmes partagés
      if (localStorage.getItem("tono_shared") === null) return 0;
      var now = titles(), raw = localStorage.getItem(TSEEN);
      var old = list(TSEEN), fresh_ = now.filter(function (t) { return old.indexOf(t) < 0; });
      if (raw === null || (typeof view !== "undefined" && view === "tono" && current === null)) {
        if (raw === null || fresh_.length) localStorage.setItem(TSEEN, JSON.stringify(old.concat(fresh_)));
        return 0;
      }
      return fresh_.length;
    }
    function badge(el, n) {
      var b = el.querySelector(":scope > .nbdg");
      if (!n) { if (b) b.remove(); return; }
      var txt = n > 9 ? "9+" : String(n);
      if (!b) { b = document.createElement("i"); b.className = "nbdg"; el.appendChild(b); }
      if (b.textContent !== txt) b.textContent = txt;
    }
    function draw() {
      var ses = session(), on = ses && (ses.uid || ses.guest);
      var m = on && ses.uid ? nMsg : 0, t = on ? newTonos() : 0;
      var cm = document.getElementById("cm"); if (cm) badge(cm, m + t);
      document.querySelectorAll('.panel [data-nav="chat"]').forEach(function (e) { badge(e, m); });
      document.querySelectorAll('.panel [data-nav="tono"]').forEach(function (e) { badge(e, t); });
    }
    async function poll() {
      var ses = session();
      if (asking || document.hidden || !ses || !ses.uid || ses.guest) { draw(); return; }
      asking = true;
      try {
        var r = await ses.sb.from("chat_messages").select("id,sender,recipient").order("id", { ascending: false }).limit(500);
        if (!r.error && session().uid === ses.uid) {
          var s = {}; try { s = JSON.parse(localStorage.getItem("chat.seen." + ses.uid) || "{}") || {}; } catch (e) {}
          nMsg = r.data.filter(function (x) { return x.recipient === ses.uid && x.id > (s[x.sender] || 0); }).length;
        }
      } catch (e) {}
      asking = false; draw();
    }
    var st = document.createElement("style");
    st.textContent = ".cm{position:relative}.nbdg{display:inline-block;min-width:20px;height:20px;border-radius:10px;background:#e0312b;color:#fff;font:700 12px/20px system-ui,sans-serif;font-style:normal;text-align:center;padding:0 5px;box-sizing:border-box;letter-spacing:0}" +
      ".cm>.nbdg{position:absolute;top:-2px;right:-6px;pointer-events:none}.panel .o>.nbdg{margin-left:10px;vertical-align:middle}";
    document.head.appendChild(st);
    var root = document.getElementById("app"), queued = false;
    if (root) new MutationObserver(function () {   // l'écran a été redessiné : on remet les repères
      if (queued) return; queued = true;
      requestAnimationFrame(function () { queued = false; draw(); });
    }).observe(root, { childList: true, subtree: true });
    window.__chatPoll = poll;
    setInterval(poll, 8000);
    setTimeout(poll, 1500);
    document.addEventListener("visibilitychange", function () { if (!document.hidden) poll(); });
  })();
})();
