import { useState } from "react";

/* Страница-сопроводитель к нативному Android-проекту «Профиль Браузер».
   Сам браузер — Kotlin + Jetpack Compose (папка android/), а не веб-страница. */

const APK_RELEASE = { href: "./profile-browser.apk", size: "3.7 МБ (3 904 385 байт)" };
const APK_DEBUG = { href: "./profile-browser-debug.apk", size: "56.3 МБ (59 080 377 байт)" };
const SRC_ZIP = { href: "./profile-browser-android-src.zip", size: "0.1 МБ (135 620 байт)" };

type Row = [string, string];

const files: Row[] = [
  ["App.kt", "Application: в слот-процессе — приёмник команды «остановить»; в главном — чистка осиротевших каталогов WebView."],
  ["MainActivity.kt, ui/*.kt", "Главный процесс, только Compose UI: профили, редактор (4 вкладки), менеджер прокси, проверка, настройки, «Ограничения», «О приложении». WebView здесь не создаётся."],
  ["data/Models.kt, Repo.kt", "Profile, ProxyEntry, FingerprintConfig (kotlinx.serialization); единственный писатель данных; слоты; wipe через «поколение» каталога."],
  ["data/SecretStore.kt", "EncryptedSharedPreferences (AES256-GCM/SIV, ключ в Keystore) для логина и пароля прокси."],
  ["data/ConfigProvider.kt", "Закрытый ContentProvider: слот-процесс получает конфиг профиля, шлёт статус и куки."],
  ["data/Backup.kt", "Экспорт/импорт: PBKDF2-HMAC-SHA256 (210 000) + AES-256-GCM, формат PBX1."],
  ["net/Upstream.kt", "Туннели в HTTP / HTTPS / SOCKS5 (RFC 1928/1929, ATYP=3 → DNS у прокси), пробы живости."],
  ["net/LocalProxy.kt", "Локальный HTTP/CONNECT-прокси 127.0.0.1:random. Kill switch: DOWN → рвёт все туннели, отвечает 503, fallback на DIRECT отсутствует."],
  ["net/ProxyTools.kt", "Парсер строк прокси, HTTP(S)-клиент поверх туннеля, проверка IP/страны/ISP/задержки."],
  ["fp/DevicePresets.kt, Quality.kt", "Каталог устройств, reduced-UA Chrome, локали по стране, валидатор согласованности, отчёт о качестве маскировки."],
  ["fp/FingerprintScript.kt", "JS для addDocumentStartJavaScript: navigator, screen, tz, WebGL, canvas/audio, battery, media, WebRTC, geo."],
  ["slot/SlotControl.kt", "10 отдельных Activity-классов BrowserSlot0..9Activity, у каждого android:process=\":slotN\" (не activity-alias)."],
  ["slot/BrowserActivity.kt", "setDataDirectorySuffix до первого обращения к WebView, защита от «грязного» процесса, выгрузка кук для бэкапа."],
  ["slot/BrowserViewModel.kt", "Вкладки, ProxyController (только 127.0.0.1:port), kill switch, инкогнито через MULTI_PROFILE, закладки, загрузки."],
  ["slot/BrowserScreens.kt, LeakCheck.kt", "Compose-браузер и экран «Проверка утечек»: ожидалось / сайт видит."],
  ["slot/Downloads.kt, DiagnosticsActivity.kt", "Загрузки через прокси профиля (не DownloadManager); диагностика WebView в отдельном процессе :diag."],
];

const deviceChecks: [string, string][] = [
  ["MULTI_PROFILE поддержан?", "Проверка → «Диагностика WebView». Часто — НЕТ (нужен мультипроцессный режим WebView). Тогда недоступно только инкогнито; изоляция профилей от этого не зависит — она процессная."],
  ["PROXY_OVERRIDE поддержан?", "Там же. Если нет — профили с прокси не запускаются (экран «Запуск заблокирован»), DIRECT запускается."],
  ["Per-profile прокси работает?", "Откройте два профиля с разными прокси → «Проверить себя» в каждом: публичный IP различается и совпадает с IP из менеджера прокси."],
  ["WebRTC не течёт?", "В «Проверке утечек» строка WebRTC = off. Для контроля включите WebRTC у тестового профиля и сравните с внешним WebRTC-тестом."],
  ["DNS не утекает?", "Строка «Локальные DNS-запросы» = 0 для профиля с прокси (счётчик самого приложения). Системный DNS проверяйте снифером (PCAPdroid/tcpdump на точке доступа): во время работы профиля не должно быть DNS-запросов на имена сайтов."],
  ["DOCUMENT_START_SCRIPT", "Если не поддержан — подмена внедряется поздно (красная строка в отчёте). Обновите Android System WebView."],
  ["Accept-Language и X-Requested-With", "Видны в тесте (httpbin.org/headers через туннель). Язык берётся из локали процесса, заголовок X-Requested-With отключается через REQUESTED_WITH_HEADER_ALLOW_LIST."],
];

const tests: [string, string[]][] = [
  ["Изоляция профилей", [
    "Создайте профили A и B. В A зайдите на сайт со своим аккаунтом и сохраните что-нибудь в localStorage.",
    "Откройте B и тот же сайт: сессии нет, cookies и localStorage пусты. В «Недавних» профили — отдельные задачи (по процессу на профиль).",
    "Wipe профиля A → откройте A: сессии нет. Суффикс каталога сменился (вкладка «Основное»: …g1), старый каталог app_webview_pf…g0 удалён (размер данных приложения упал).",
  ]],
  ["Прокси не течёт при обрыве", [
    "Откройте профиль с авторизованным SOCKS5/HTTP-прокси, дождитесь IP в «Проверить себя».",
    "Отключите прокси на сервере. В течение ~10 с появляется красный баннер «Прокси недоступен», страница скрыта, загрузка остановлена.",
    "Откройте любой сайт: 503 kill switch, без прямого трафика. Включите прокси → «Повторить» → баннер исчезает.",
    "Для контроля запустите PCAPdroid/tcpdump: в обрыв нет соединений устройства к адресам сайтов — только попытки достучаться до IP прокси.",
    "Включите и выключите режим полёта: туннель восстанавливается без перезапуска профиля.",
  ]],
  ["Консистентность отпечатка", [
    "«Проверить себя»: UA, platform, cores, memory, screen, DPR, WebGL — зелёные (совпадают с пресетом).",
    "Закройте и откройте профиль: хеш canvas прежний (детерминированный шум); у другого профиля — другой.",
    "Смените пресет: память и ядра сбрасываются на допустимые для модели; недопустимые значения выбрать нельзя.",
    "Смените страну прокси: таймзона и языки подстраиваются; ручная неверная таймзона даёт красную строку в отчёте.",
  ]],
];

function Section(props: { id: string; title: string; children: React.ReactNode }) {
  return (
    <section id={props.id} className="scroll-mt-20 rounded-2xl border border-white/10 bg-white/[0.04] p-6 sm:p-8">
      <h2 className="mb-4 text-xl font-semibold text-white sm:text-2xl">{props.title}</h2>
      <div className="space-y-4 leading-relaxed text-slate-300">{props.children}</div>
    </section>
  );
}

function Code(props: { children: string }) {
  return (
    <pre className="overflow-x-auto rounded-xl bg-black/50 p-4 text-[13px] leading-6 text-emerald-200">
      <code>{props.children}</code>
    </pre>
  );
}

export default function App() {
  const [tab, setTab] = useState(0);
  const downloads: [string, typeof APK_RELEASE][] = [
    ["Release APK (R8)", APK_RELEASE],
    ["Debug APK", APK_DEBUG],
    ["Исходники (zip)", SRC_ZIP],
  ];
  return (
    <div className="min-h-screen bg-gradient-to-b from-slate-950 via-slate-900 to-slate-950 text-slate-200">
      <header className="sticky top-0 z-10 border-b border-white/10 bg-slate-950/80 backdrop-blur">
        <nav className="mx-auto flex max-w-5xl flex-wrap items-center gap-x-5 gap-y-1 px-4 py-3 text-sm">
          <span className="font-semibold text-white">Профиль Браузер</span>
          {[["apk", "APK"], ["arch", "Архитектура"], ["files", "Файлы"], ["device", "Проверить на устройстве"], ["build", "Сборка"], ["tests", "Тест-план"]].map(([id, t]) => (
            <a key={id} href={`#${id}`} className="text-slate-400 hover:text-white">{t}</a>
          ))}
        </nav>
      </header>

      <main className="mx-auto max-w-5xl space-y-6 px-4 py-10">
        <div>
          <p className="mb-2 text-sm font-medium uppercase tracking-widest text-sky-400">Нативное приложение Android · Kotlin · Jetpack Compose · один модуль · один APK</p>
          <h1 className="text-3xl font-bold text-white sm:text-5xl">Профиль Браузер</h1>
          <p className="mt-4 max-w-3xl text-lg text-slate-300">
            Личный мультипрофильный браузер: у каждого профиля свой процесс Android с изолированными данными WebView, свой прокси-туннель с логином/паролем,
            kill switch и согласованный «отпечаток устройства» из каталога пресетов. Это не веб-страница и не обёртка — здесь только описание и ссылка на APK.
          </p>
        </div>

        <Section id="apk" title="APK и исходники">
          <div className="rounded-xl border border-emerald-400/30 bg-emerald-400/10 p-4 text-emerald-100">
            APK собран в этой среде командой <code className="rounded bg-black/40 px-1">./gradlew assembleRelease</code> (Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21, compileSdk 35, minSdk 28).
            Подпись — личный ключ <code className="rounded bg-black/40 px-1">app/signing/personal.jks</code> (для публикации замените на свой).
          </div>
          <div className="grid gap-3 sm:grid-cols-3">
            {downloads.map(([t, f]) => (
              <a key={t} href={f.href} download className="rounded-xl border border-white/10 bg-white/5 p-4 transition hover:border-sky-400/60 hover:bg-white/10">
                <div className="font-semibold text-white">{t}</div>
                <div className="text-sm text-slate-400">{f.size}</div>
              </a>
            ))}
          </div>
          <div className="rounded-xl border border-amber-400/30 bg-amber-400/10 p-4 text-amber-100">
            <b>Честно о проверке.</b> Проект компилируется, APK собирается и подписывается; манифест просит у системы только INTERNET и ACCESS_NETWORK_STATE
            (androidx добавляет ещё внутреннее разрешение приложения DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION для приёмника команд — оно не выдаётся пользователю);
            JavaScript-подмена проверена в Node (синтаксис, часовой пояс с переходом на летнее время, нативный вид функций).
            На физическом устройстве или эмуляторе приложение <b>здесь не запускалось</b> — в среде сборки нет Android-устройства. Поведение WebView и прокси на вашем телефоне
            проверяйте по разделам «Проверить на устройстве» и «Тест-план».
          </div>
        </Section>

        <Section id="arch" title="1. Архитектура и ключевое решение">
          <div className="rounded-xl border border-rose-400/30 bg-rose-400/10 p-4 text-rose-100">
            <b>Профиль-уровневого прокси в androidx.webkit нет.</b> Я разобрал публичный API androidx.webkit 1.18: у <code>Profile</code> есть только <code>getCookieManager / getWebStorage /
            getGeolocationPermissions / getServiceWorkerController</code> (и новые prefetch/header-методы), но нет <code>setProxyOverride</code>. <code>ProxyController</code> действует на <b>весь процесс</b>.
            Поэтому «один профиль — один прокси» при одновременной работе возможен только так: <b>один Android-процесс на профиль</b>.
          </div>
          <ul className="list-disc space-y-2 pl-6">
            <li><b>Изоляция:</b> каждый профиль — отдельный процесс (<code>android:process=":slotN"</code>, отдельный класс <code>BrowserSlotNActivity</code>) и свой каталог <code>WebView.setDataDirectorySuffix("pf&lt;id&gt;g&lt;поколение&gt;")</code>. Cookies, localStorage, IndexedDB, кэш, service worker и разрешения лежат в разных каталогах.</li>
            <li><b>MULTI_PROFILE</b> проверяется через <code>WebViewFeature.isFeatureSupported</code> и используется для вкладок инкогнито (временный <code>Profile</code> удаляется после закрытия). Если не поддержан — инкогнито недоступно, остальное работает.</li>
            <li><b>Прокси:</b> в процессе слота поднимается локальный HTTP/CONNECT-прокси на <code>127.0.0.1:random</code>. В <code>ProxyController</code> единственное правило <code>127.0.0.1:port</code> — без <code>addDirect()</code>. Он туннелирует в upstream HTTP / HTTPS / SOCKS5 с авторизацией; для SOCKS5 имя узла передаётся прокси (ATYP=3, socks5h) — DNS выполняет прокси.</li>
            <li><b>Kill switch:</b> проба upstream каждые 7 с и при каждом сбое. DOWN → рвутся все активные сокеты, новые запросы получают 503, <code>shouldInterceptRequest</code> блокирует всё, вкладки останавливаются, в UI красный баннер. Если WebView не поддерживает PROXY_OVERRIDE, профиль с прокси вообще не запускается.</li>
            <li><b>Wipe</b> — не about:blank: меняется «поколение» каталога данных, процесс останавливается, создаётся новый пустой каталог, старый удаляется.</li>
            <li><b>Главный процесс WebView не создаёт</b>; конфигурацию слоты получают через закрытый ContentProvider.</li>
            <li><b>Загрузки</b> идут через локальный прокси профиля, а не через DownloadManager (он обошёл бы прокси). Отключены Safe Browsing и метрики WebView (иначе адреса уходили бы в Google мимо прокси), убран заголовок X-Requested-With (имя пакета). UA — «reduced», как у настоящего Chrome на Android (<code>Android 10; K</code>), без маркера <code>; wv)</code>.</li>
          </ul>
          <Code>{`Главный процесс (Compose UI)               Процесс профиля :slotN (Compose + WebView)
┌──────────────────────────────┐ Provider ┌──────────────────────────────────────────────┐
│ Repo (profiles/proxies/…)    │◄────────►│ BrowserViewModel                             │
│ SecretStore (EncryptedPrefs) │ config   │  ├ WebView ─ ProxyController → 127.0.0.1:P   │
│ Менеджер прокси, экспорт     │ + state  │  ├ LocalProxy :P  (kill switch: DOWN ⇒ 503)  │
└──────────────────────────────┘          │  └ fingerprint JS (document-start)           │
                                          └──────────────► upstream HTTP/HTTPS/SOCKS5 ───┘`}</Code>
        </Section>

        <Section id="files" title="2. Файлы проекта (android/app/src/main/java/app/profilebrowser)">
          <div className="overflow-hidden rounded-xl border border-white/10">
            <table className="w-full text-left text-sm">
              <tbody>
                {files.map(([f, d]) => (
                  <tr key={f} className="border-b border-white/5 align-top last:border-0">
                    <td className="bg-white/[0.03] px-3 py-2 font-mono text-sky-300">{f}</td>
                    <td className="px-3 py-2 text-slate-300">{d}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p>Также: <code>AndroidManifest.xml</code> (10 слотов, диагностика, 2 провайдера), <code>res/values/strings.xml</code> (все строки на русском), светлая/тёмная темы, адаптивная иконка. Портрет/ландшафт: <code>configChanges</code> + ViewModel — активность не пересоздаётся, профиль не перезапускается.</p>
        </Section>

        <Section id="limits" title="3. Что подменяется, а что нет (то же — на экране приложения)">
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="rounded-xl bg-emerald-400/10 p-4">
              <div className="mb-2 font-semibold text-emerald-200">Подменяется (только JavaScript)</div>
              <p className="text-sm">userAgent, platform, languages, hardwareConcurrency, deviceMemory, maxTouchPoints, userAgentData; screen.*, devicePixelRatio; часовой пояс (Intl и Date); WebGL VENDOR/RENDERER; шум canvas и AudioContext (детерминированный); getBattery; enumerateDevices → []; WebRTC (удаление API); геолокация и её Permissions.</p>
            </div>
            <div className="rounded-xl bg-rose-400/10 p-4">
              <div className="mb-2 font-semibold text-rose-200">Не подменяется</div>
              <p className="text-sm">TLS/JA3/JA4, HTTP/2 и HTTP/3, порядок заголовков; Client Hints в заголовках (при кастомном UA WebView их не шлёт — это сам по себе сигнал); версия движка; системный DNS и нативные приложения; шрифты, плагины, параметры WebGL; реальные innerWidth и media-запросы; UDP/STUN вне JS-блокировки.</p>
            </div>
          </div>
        </Section>

        <Section id="device" title="4. Ограничения реализации — что проверить на устройстве">
          <div className="space-y-3">
            {deviceChecks.map(([q, a]) => (
              <div key={q} className="rounded-xl border border-white/10 bg-white/[0.03] p-4">
                <div className="font-medium text-white">{q}</div>
                <div className="mt-1 text-sm text-slate-300">{a}</div>
              </div>
            ))}
          </div>
          <ul className="list-disc space-y-1 pl-6 text-sm">
            <li>Максимум 10 профилей: по процессу на профиль, классы объявлены в манифесте.</li>
            <li>Локальный прокси слушает loopback: пока профиль открыт, другое приложение теоретически может подключиться к его порту.</li>
            <li>«Грязный» процесс слота (уже обслуживал другой профиль) завершается, профиль нужно открыть снова — смешения данных нет.</li>
            <li>Не поддержаны: полноэкранное видео, blob:-загрузки, печать, менеджер паролей.</li>
            <li>Каталог устройств — правдоподобные значения; сверяйте с реальными моделями.</li>
            <li>VpnService не используется: он один на устройство и не даёт разных IP одновременным профилям.</li>
          </ul>
        </Section>

        <Section id="build" title="5. Сборка APK">
          <Code>{`# JDK 17 и Android SDK (platform 35, build-tools 34)
cd android
echo "sdk.dir=/путь/к/Android/Sdk" > local.properties
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/release/app-release.apk

# при ~2 ГБ ОЗУ: org.gradle.jvmargs=-Xmx1000m и kotlin.compiler.execution.strategy=in-process (уже в gradle.properties)`}</Code>
          <p className="text-sm">Android Studio: File → Open → папка <code>android</code>. Для публикации замените ключ в <code>app/build.gradle.kts</code> (signingConfigs).</p>
        </Section>

        <Section id="tests" title="6. Тест-план">
          <div className="flex flex-wrap gap-2">
            {tests.map(([t], i) => (
              <button key={t} onClick={() => setTab(i)} className={`rounded-full px-4 py-1.5 text-sm transition ${tab === i ? "bg-sky-500 text-white" : "bg-white/10 text-slate-300 hover:bg-white/20"}`}>{t}</button>
            ))}
          </div>
          <ol className="list-decimal space-y-2 pl-6">
            {tests[tab][1].map((s) => <li key={s}>{s}</li>)}
          </ol>
        </Section>

        <Section id="legal" title="Ответственность">
          <p>Обход правил площадок, мультиаккаунтинг для обмана и любой фрод незаконны. Приложение — для разделения собственных сессий и тестирования приватности; оно не автоматизирует регистрацию, не обходит блокировки и капчи и не выполняет массовых действий. Ответственность лежит на пользователе. Нет аккаунтов, синхронизации, аналитики, рекламы и трекеров.</p>
        </Section>
      </main>
    </div>
  );
}
