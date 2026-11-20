/*
 * GlucoVista para ESP32 "Cheap Yellow Display" (ESP32-2432S028R)
 * -----------------------------------------------------------------
 * Monitor de glucosa de velador: lee LibreLinkUp o Nightscout por WiFi
 * y muestra el valor gigante, la flecha de tendencia y la antigüedad.
 *
 * - Primera vez: crea la red WiFi "GlucoVista-XXXX" (clave: glucovista).
 *   Conéctate con el celular y abre http://192.168.4.1 para configurar.
 * - Toque corto en la pantalla (o botón BOOT): modo noche on/off.
 * - Mantener 4 segundos: volver a la configuración.
 *
 * Herramienta secundaria de visualización. No es un dispositivo médico.
 */

#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <WebServer.h>
#include <DNSServer.h>
#include <Preferences.h>
#include <ArduinoJson.h>
#include <TFT_eSPI.h>
#include <XPT2046_Touchscreen.h>
#include <time.h>
#include "cert_bundle.h"

#define FW_VERSION "1.0.0"

// ---- Pines de la Cheap Yellow Display ----
#define XPT_IRQ   36
#define XPT_MOSI  32
#define XPT_MISO  39
#define XPT_CLK   25
#define XPT_CS    33
#define BL_PIN    21
#define LED_R     4
#define LED_G     16
#define LED_B     17
#define BOOT_BTN  0

#define BL_CHANNEL 0
#define BL_DAY     255
#define BL_NIGHT   18

#define FETCH_EVERY_MS   60000UL
#define LONG_PRESS_MS    4000UL
#define REBOOT_NO_DATA_MS (30UL * 60UL * 1000UL)
#define AP_PASSWORD      "glucovista"

TFT_eSPI tft;
SPIClass touchSPI(VSPI);
XPT2046_Touchscreen ts(XPT_CS, XPT_IRQ);
Preferences prefs;
WebServer server(80);
DNSServer dns;

// ---------------------------------------------------------------
// Configuración guardada
// ---------------------------------------------------------------
struct Config {
  String ssid, wpass;
  String src;            // "llu" | "ns"
  String email, lpass, region;
  String nsurl, nstoken;
  String name, tz;
  int ulow, low, high, uhigh, stale;
  bool invert, swapRB, flip, night;
} cfg;

void loadConfig() {
  prefs.begin("gv", true);
  cfg.ssid    = prefs.getString("ssid", "");
  cfg.wpass   = prefs.getString("wpass", "");
  cfg.src     = prefs.getString("src", "llu");
  cfg.email   = prefs.getString("email", "");
  cfg.lpass   = prefs.getString("lpass", "");
  cfg.region  = prefs.getString("region", "global");
  cfg.nsurl   = prefs.getString("nsurl", "");
  cfg.nstoken = prefs.getString("nstoken", "");
  cfg.name    = prefs.getString("name", "GlucoVista");
  cfg.tz      = prefs.getString("tz", "<-04>4<-03>,M9.1.6/24,M4.1.6/24");
  cfg.ulow    = prefs.getInt("ulow", 55);
  cfg.low     = prefs.getInt("low", 70);
  cfg.high    = prefs.getInt("high", 180);
  cfg.uhigh   = prefs.getInt("uhigh", 250);
  cfg.stale   = prefs.getInt("stale", 5);
  cfg.invert  = prefs.getBool("invert", false);
  cfg.swapRB  = prefs.getBool("swaprb", false);
  cfg.flip    = prefs.getBool("flip", false);
  cfg.night   = prefs.getBool("night", false);
  prefs.end();
}

void saveNight() {
  prefs.begin("gv", false);
  prefs.putBool("night", cfg.night);
  prefs.end();
}

// ---------------------------------------------------------------
// Última lectura
// ---------------------------------------------------------------
// trend: -3 doble baja, -2 baja, -1 baja lento, 0 estable, 1 sube lento, 2 sube, 3 doble sube, 99 desconocida
struct Reading {
  bool   ok = false;
  int    mgdl = 0;
  int    trend = 99;
  time_t ts = 0;
  String patient;
  String error;
} rd;

unsigned long lastFetchMs = 0;
unsigned long lastSuccessMs = 0;
int lastDrawnMinute = -1;

// ---------------------------------------------------------------
// Colores (idénticos a la app Android)
// ---------------------------------------------------------------
uint16_t rgb(uint8_t r, uint8_t g, uint8_t b) {
  return cfg.swapRB ? tft.color565(b, g, r) : tft.color565(r, g, b);
}
uint16_t C_BG()      { return rgb(7, 10, 18); }
uint16_t C_OLD()     { return rgb(140, 149, 168); }   // sin datos recientes
uint16_t C_TEXT()    { return rgb(238, 242, 249); }
uint16_t C_MUTED()   { return rgb(163, 174, 198); }

uint16_t rangeColor(int v, const char** label) {
  if (v <= cfg.ulow)  { *label = "URGENTE BAJA"; return rgb(255, 77, 106); }
  if (v <  cfg.low)   { *label = "BAJA"; return rgb(255, 159, 69); }
  if (v >= cfg.uhigh) { *label = "URGENTE ALTA"; return rgb(196, 139, 255); }
  if (v >  cfg.high)  { *label = "ALTA"; return rgb(255, 216, 77); }
  *label = "EN RANGO";
  return rgb(61, 220, 151);
}

// ---------------------------------------------------------------
// Utilidades
// ---------------------------------------------------------------
bool timeValid() { return time(nullptr) > 1700000000; }

long minutesAgo() {
  if (!rd.ts || !timeValid()) return -1;
  long m = (long)((time(nullptr) - rd.ts + 30) / 60);
  return m < 0 ? 0 : m;
}

void setBacklight() {
  ledcWrite(BL_CHANNEL, cfg.night ? BL_NIGHT : BL_DAY);
}

void setBacklightFull() { ledcWrite(BL_CHANNEL, BL_DAY); }

String htmlEscape(const String& s) {
  String o;
  for (size_t i = 0; i < s.length(); i++) {
    char c = s[i];
    if (c == '&') o += "&amp;";
    else if (c == '<') o += "&lt;";
    else if (c == '>') o += "&gt;";
    else if (c == '"') o += "&quot;";
    else o += c;
  }
  return o;
}

// ---------------------------------------------------------------
// RED: LibreLinkUp y Nightscout  (IMPLEMENTAR AQUÍ)
// ---------------------------------------------------------------
// Contrato:
//   bool fetchLLU();   // LibreLinkUp con cfg.email / cfg.lpass / cfg.region
//   bool fetchNS();    // Nightscout con cfg.nsurl / cfg.nstoken
// En éxito: llenar rd.mgdl (mg/dL), rd.trend (-3..3, o 99 si se desconoce),
//           rd.ts (epoch UTC en segundos de la lectura), rd.patient (opcional),
//           rd.error = "" y devolver true.
// En error: rd.error = mensaje corto en español y devolver false SIN tocar
//           rd.mgdl / rd.trend / rd.ts (se conserva la última lectura válida).
// Disponibles: cfg, rd, timeValid(), x509_crt_bundle (certificados raíz para
//   WiFiClientSecure::setCACertBundle), ArduinoJson 7, HTTPClient, mbedtls.

// Implementación de GlucoVista 2.0: HTTPS validado con los certificados raíz de x509_crt_bundle.

#include "mbedtls/md.h"

#define LLU_DEFAULT_VERSION "4.16.0"
#define LLU_MAX_STEPS 4
#define HTTP_TIMEOUT_MS 15000

// Sesión de LibreLinkUp en RAM (se reutiliza hasta que vence o el servidor la rechaza).
String lluToken, lluAccount, lluServer, lluVersion, lluOwner;
long long lluExpires = 0;

String sha256Hex(const String& s) {
  uint8_t out[32];
  const mbedtls_md_info_t* info = mbedtls_md_info_from_type(MBEDTLS_MD_SHA256);
  mbedtls_md(info, (const unsigned char*)s.c_str(), s.length(), out);
  char hex[65];
  for (int i = 0; i < 32; i++) snprintf(hex + i * 2, 3, "%02x", out[i]);
  hex[64] = 0;
  return String(hex);
}

String urlEncode(const String& s) {
  String o;
  const char* hex = "0123456789ABCDEF";
  for (size_t i = 0; i < s.length(); i++) {
    uint8_t c = s[i];
    if (isalnum(c) || c == '-' || c == '_' || c == '.' || c == '~') o += (char)c;
    else { o += '%'; o += hex[c >> 4]; o += hex[c & 15]; }
  }
  return o;
}

String lluServerFor(String region) {
  region.trim();
  region.toLowerCase();
  if (region == "" || region == "global" || region == "auto") return "https://api.libreview.io";
  return "https://api-" + region + ".libreview.io";
}

// Días desde 1970-01-01 (calendario gregoriano proléptico).
long daysFromCivil(int y, int m, int d) {
  y -= m <= 2;
  long era = (y >= 0 ? y : y - 399) / 400;
  long yoe = y - era * 400;
  long doy = (153L * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1;
  long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
  return era * 146097L + doe - 719468L;
}

// "M/d/yyyy h:mm:ss AM/PM". utc=true: FactoryTimestamp; false: Timestamp en hora local.
// Devuelve 0 si no se puede leer (la lectura NO se toma como actual).
time_t parseLluTime(const char* s, bool utc) {
  if (!s || !*s) return 0;
  int mo = 0, d = 0, y = 0, h = 0, mi = 0, se = 0;
  char ap[4] = {0};
  int n = sscanf(s, "%d/%d/%d %d:%d:%d %3s", &mo, &d, &y, &h, &mi, &se, ap);
  if (n < 6) {
    se = 0;
    n = sscanf(s, "%d/%d/%d %d:%d %3s", &mo, &d, &y, &h, &mi, ap);
    if (n < 5) return 0;
  }
  if (mo < 1 || mo > 12 || d < 1 || d > 31 || y < 2000 || y > 2100 || mi > 59 || se > 59) return 0;
  char a = toupper((unsigned char)ap[0]);
  if (a == 'A' || a == 'P') {
    if (h < 1 || h > 12) return 0;
    if (h == 12) h = 0;
    if (a == 'P') h += 12;
  } else if (h > 23) {
    return 0;
  }
  if (utc) return (time_t)(daysFromCivil(y, mo, d) * 86400L + h * 3600L + mi * 60L + se);
  struct tm t = {};
  t.tm_year = y - 1900; t.tm_mon = mo - 1; t.tm_mday = d;
  t.tm_hour = h; t.tm_min = mi; t.tm_sec = se; t.tm_isdst = -1;
  time_t r = mktime(&t);   // usa la zona horaria configurada (configTzTime)
  return r < 0 ? 0 : r;
}

// LibreLinkUp TrendArrow 1..5 -> -2..2 (no tiene flechas dobles).
int lluTrend(int a) {
  if (a >= 1 && a <= 5) return a - 3;
  return 99;
}

// Nightscout direction -> -3..3.
int nsTrend(const char* d) {
  if (!d) return 99;
  if (!strcmp(d, "DoubleUp")) return 3;
  if (!strcmp(d, "SingleUp")) return 2;
  if (!strcmp(d, "FortyFiveUp")) return 1;
  if (!strcmp(d, "Flat")) return 0;
  if (!strcmp(d, "FortyFiveDown")) return -1;
  if (!strcmp(d, "SingleDown")) return -2;
  if (!strcmp(d, "DoubleDown")) return -3;
  return 99;
}

// kind: 0 = Nightscout, 1 = LibreLinkUp sin sesión, 2 = LibreLinkUp con sesión.
// Devuelve el código HTTP (<= 0 si no hubo conexión). doc queda nulo si la respuesta no es JSON.
int httpJson(const char* method, const String& url, const String& body, int kind,
             JsonDocument& doc, JsonDocument& filter, String& err) {
  doc.clear();
  bool tls = url.startsWith("https://");
  WiFiClientSecure secure;
  WiFiClient plain;
  if (tls) {
    secure.setCACertBundle(x509_crt_bundle);   // certificados raíz: validación real
    secure.setTimeout(HTTP_TIMEOUT_MS / 1000);
  }
  HTTPClient http;
  http.useHTTP10(true);          // sin "chunked": se puede leer el flujo directo con ArduinoJson
  http.setReuse(false);
  http.setTimeout(HTTP_TIMEOUT_MS);
  http.setConnectTimeout(HTTP_TIMEOUT_MS);
  bool ok = tls ? http.begin(secure, url) : http.begin(plain, url);
  if (!ok) { err = "Direccion invalida"; return -1; }
  http.addHeader("Accept", "application/json");
  http.addHeader("Cache-Control", "no-cache");
  if (kind > 0) {
    http.addHeader("product", "llu.android");
    http.addHeader("version", lluVersion);
    http.addHeader("Content-Type", "application/json");
    http.setUserAgent("Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
    if (kind == 2) {
      http.addHeader("Authorization", "Bearer " + lluToken);
      http.addHeader("Account-Id", lluAccount);
    }
  }
  int code = strcmp(method, "POST") == 0 ? http.POST(body) : http.GET();
  if (code <= 0) {
    err = tls ? "Sin conexion segura al servidor" : "Sin conexion al servidor";
    http.end();
    return code;
  }
  DeserializationError e = deserializeJson(doc, http.getStream(), DeserializationOption::Filter(filter));
  http.end();
  if (e) doc.clear();
  return code;
}

bool lluLogin() {
  if (lluVersion == "") {
    prefs.begin("gv", true);
    lluVersion = prefs.getString("lluver", LLU_DEFAULT_VERSION);
    prefs.end();
  }
  String server = lluServerFor(cfg.region);
  JsonDocument filter;
  filter["status"] = true;
  filter["data"]["redirect"] = true;
  filter["data"]["region"] = true;
  filter["data"]["minimumVersion"] = true;
  filter["data"]["authTicket"]["token"] = true;
  filter["data"]["authTicket"]["expires"] = true;
  filter["data"]["user"]["id"] = true;
  JsonDocument b;
  b["email"] = cfg.email;
  b["password"] = cfg.lpass;
  String payload;
  serializeJson(b, payload);

  for (int step = 0; step <= LLU_MAX_STEPS; step++) {
    JsonDocument doc;
    String err;
    int code = httpJson("POST", server + "/llu/auth/login", payload, 1, doc, filter, err);
    if (code <= 0) { rd.error = err; return false; }
    if (code == 429) { rd.error = "LibreLinkUp: espera unos minutos"; return false; }
    if (doc.isNull()) { rd.error = "LibreLinkUp: respuesta HTTP " + String(code); return false; }
    int status = doc["status"] | -1;
    JsonVariant data = doc["data"];
    String minv = data["minimumVersion"] | "";
    minv.trim();
    if (minv.length() && minv.length() < 16 && minv != lluVersion) {
      lluVersion = minv;                 // repetir con la versión mínima y recordarla
      prefs.begin("gv", false);
      prefs.putString("lluver", lluVersion);
      prefs.end();
      continue;
    }
    if (data["redirect"] | false) {
      String reg = data["region"] | "";
      reg.toLowerCase();
      if (reg.length() < 2 || reg.length() > 5) { rd.error = "LibreLinkUp: region invalida"; return false; }
      server = lluServerFor(reg);      // repetir contra el servidor regional
      continue;
    }
    if (status == 4) { rd.error = "Acepta terminos en app LibreLinkUp"; return false; }
    String tok = data["authTicket"]["token"] | "";
    if (tok == "") {
      rd.error = code >= 500 ? "LibreLinkUp no responde" : "LibreLinkUp: correo o clave mal";
      return false;
    }
    String uid = data["user"]["id"] | "";
    if (uid == "") { rd.error = "LibreLinkUp: ingreso incompleto"; return false; }
    lluToken = tok;
    lluExpires = data["authTicket"]["expires"].as<long long>();
    if (lluExpires > 100000000000LL) lluExpires /= 1000;
    lluAccount = sha256Hex(uid);       // Account-Id = SHA-256 hex minúscula de user.id
    lluServer = server;
    return true;
  }
  rd.error = "LibreLinkUp: demasiadas redirecciones";
  return false;
}

bool lluSessionOk() {
  if (lluToken == "" || lluOwner != cfg.email + "|" + cfg.region) return false;
  if (!timeValid() || lluExpires <= 0) return true;
  return lluExpires - 300 > (long long)time(nullptr);
}

// 1 = lectura ok, 0 = error (rd.error), -1 = sesión rechazada (401/403)
int lluReadConnections() {
  JsonDocument filter;
  filter["status"] = true;
  JsonObject f0 = filter["data"][0].to<JsonObject>();
  f0["firstName"] = true;
  f0["lastName"] = true;
  JsonObject gm = f0["glucoseMeasurement"].to<JsonObject>();
  gm["ValueInMgPerDl"] = true;
  gm["Value"] = true;
  gm["TrendArrow"] = true;
  gm["FactoryTimestamp"] = true;
  gm["Timestamp"] = true;
  JsonDocument doc;
  String err;
  int code = httpJson("GET", lluServer + "/llu/connections", "", 2, doc, filter, err);
  if (code <= 0) { rd.error = err; return 0; }
  if (code == 401 || code == 403) return -1;
  if (code == 429) { rd.error = "LibreLinkUp: espera unos minutos"; return 0; }
  if (doc.isNull()) { rd.error = "LibreLinkUp: respuesta HTTP " + String(code); return 0; }
  int status = doc["status"] | 0;
  if (status == 4) { rd.error = "Acepta terminos en app LibreLinkUp"; return 0; }
  if (status != 0) { rd.error = "LibreLinkUp: error " + String(status); return 0; }
  JsonArray list = doc["data"].as<JsonArray>();
  if (list.isNull() || list.size() == 0) { rd.error = "La cuenta no sigue a ningun paciente"; return 0; }
  JsonObject chosen;
  for (JsonObject c : list) {
    if (c["glucoseMeasurement"].is<JsonObject>()) { chosen = c; break; }  // primero CON medición
  }
  if (chosen.isNull()) { rd.error = "Paciente sin mediciones"; return 0; }
  JsonObject m = chosen["glucoseMeasurement"];
  float v = m["ValueInMgPerDl"] | 0.0f;
  if (v <= 0) {
    float raw = m["Value"] | 0.0f;
    v = raw < 35 ? raw * 18.0182f : raw;   // < 35 = mmol/L
  }
  int mg = (int)lroundf(v);
  if (mg < 10 || mg > 700) { rd.error = "Lectura sin valor valido"; return 0; }
  time_t ts = parseLluTime(m["FactoryTimestamp"] | "", true);
  if (!ts) ts = parseLluTime(m["Timestamp"] | "", false);
  if (!ts) { rd.error = "Hora de lectura ilegible"; return 0; }   // nunca suponer "ahora"
  rd.mgdl = mg;
  rd.trend = lluTrend(m["TrendArrow"] | 0);
  rd.ts = ts;
  String fn = chosen["firstName"] | "", ln = chosen["lastName"] | "";
  rd.patient = fn + " " + ln;
  rd.patient.trim();
  rd.error = "";
  return 1;
}

bool fetchLLU() {
  if (cfg.email == "" || cfg.lpass == "") { rd.error = "Falta configurar LibreLinkUp"; return false; }
  String owner = cfg.email + "|" + cfg.region;
  if (!lluSessionOk()) {
    lluToken = "";
    if (!lluLogin()) return false;
    lluOwner = owner;
  }
  int r = lluReadConnections();
  if (r == -1) {                     // token rechazado: volver a ingresar una vez
    lluToken = "";
    if (!lluLogin()) return false;
    lluOwner = owner;
    r = lluReadConnections();
    if (r == -1) { lluToken = ""; rd.error = "LibreLinkUp rechazo la sesion"; return false; }
  }
  return r == 1;
}

bool fetchNS() {
  String base = cfg.nsurl;
  base.trim();
  if (base == "") { rd.error = "Falta la URL de Nightscout"; return false; }
  if (!base.startsWith("http://") && !base.startsWith("https://")) base = "https://" + base;
  while (base.endsWith("/")) base.remove(base.length() - 1);
  String url = base + "/api/v1/entries/sgv.json?count=1";
  if (cfg.nstoken.length()) url += "&token=" + urlEncode(cfg.nstoken);
  JsonDocument filter;
  filter[0]["sgv"] = true;
  filter[0]["date"] = true;
  filter[0]["direction"] = true;
  JsonDocument doc;
  String err;
  int code = httpJson("GET", url, "", 0, doc, filter, err);
  if (code <= 0) { rd.error = err; return false; }
  if (code == 401 || code == 403) { rd.error = "Nightscout: token rechazado"; return false; }
  if (code == 404) { rd.error = "Nightscout: direccion incorrecta"; return false; }
  if (code != 200) { rd.error = "Nightscout: HTTP " + String(code); return false; }
  JsonArray a = doc.as<JsonArray>();
  if (a.isNull() || a.size() == 0) { rd.error = "Nightscout sin lecturas"; return false; }
  JsonObject e = a[0];
  int sgv = (int)lround(e["sgv"] | 0.0);
  if (sgv < 10 || sgv > 700) { rd.error = "Nightscout: valor invalido"; return false; }
  double date = e["date"] | 0.0;
  if (date < 1e11) { rd.error = "Hora de lectura ilegible"; return false; }
  rd.mgdl = sgv;
  rd.trend = nsTrend(e["direction"] | "");
  rd.ts = (time_t)(date / 1000.0);
  rd.patient = "";
  rd.error = "";
  return true;
}

// ---------------------------------------------------------------
// Dibujo: dígitos de 7 segmentos escalables
// ---------------------------------------------------------------
#define DIG_W 66
#define DIG_H 128
#define DIG_T 16
#define DIG_GAP 12
#define DOT_W 24
#define ARROW_W 70

static const uint8_t SEG[11] = {0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F, 0x40};

void drawDigit(int x, int y, uint8_t mask, uint16_t col) {
  const int t = DIG_T, w = DIG_W, h = DIG_H, r = t / 2, g = 2;
  const int hx = x + t / 2 + g, hw = w - t - 2 * g;   // barras horizontales
  const int vh = h / 2 - t / 2 - 2 * g;               // altura de barras verticales
  const int vy1 = y + t / 2 + g, vy2 = y + h / 2 + g;
  if (mask & 0x01) tft.fillRoundRect(hx, y, hw, t, r, col);                 // a
  if (mask & 0x02) tft.fillRoundRect(x + w - t, vy1, t, vh, r, col);        // b
  if (mask & 0x04) tft.fillRoundRect(x + w - t, vy2, t, vh, r, col);        // c
  if (mask & 0x08) tft.fillRoundRect(hx, y + h - t, hw, t, r, col);         // d
  if (mask & 0x10) tft.fillRoundRect(x, vy2, t, vh, r, col);                // e
  if (mask & 0x20) tft.fillRoundRect(x, vy1, t, vh, r, col);                // f
  if (mask & 0x40) tft.fillRoundRect(hx, y + (h - t) / 2, hw, t, r, col);   // g
}

// texto: dígitos, '-' y '.'
int textWidth7(const String& s) {
  int w = 0;
  for (size_t i = 0; i < s.length(); i++) {
    w += (s[i] == '.') ? DOT_W : DIG_W;
    if (i + 1 < s.length()) w += DIG_GAP;
  }
  return w;
}

void draw7(const String& s, int x, int y, uint16_t col) {
  for (size_t i = 0; i < s.length(); i++) {
    char c = s[i];
    if (c == '.') {
      tft.fillCircle(x + DOT_W / 2, y + DIG_H - DIG_T / 2, DIG_T / 2 + 1, col);
      x += DOT_W;
    } else {
      uint8_t m = (c == '-') ? SEG[10] : (c >= '0' && c <= '9') ? SEG[c - '0'] : 0;
      drawDigit(x, y, m, col);
      x += DIG_W;
    }
    x += DIG_GAP;
  }
}

void drawArrowAt(int cx, int cy, float deg, int len, uint16_t col, uint16_t bg) {
  float a = deg * PI / 180.0f;
  float dx = cosf(a), dy = -sinf(a);
  float tx = cx + dx * len / 2, ty = cy + dy * len / 2;      // punta
  float bx = cx - dx * len / 2, by = cy - dy * len / 2;      // cola
  float hx = tx - dx * 24, hy = ty - dy * 24;                // base de la punta
  tft.drawWideLine(bx, by, hx, hy, 12, col, bg);
  float px = -dy, py = dx;                                   // perpendicular
  tft.fillTriangle((int)tx, (int)ty,
                   (int)(hx + px * 18), (int)(hy + py * 18),
                   (int)(hx - px * 18), (int)(hy - py * 18), col);
}

void drawTrend(int cx, int cy, int trend, uint16_t col, uint16_t bg) {
  if (trend == 99) return;
  if (trend == 3 || trend == -3) {
    float deg = trend > 0 ? 90 : -90;
    drawArrowAt(cx - 16, cy, deg, 70, col, bg);
    drawArrowAt(cx + 16, cy, deg, 70, col, bg);
    return;
  }
  static const float degs[] = {-90, -45, 0, 45, 90};
  drawArrowAt(cx, cy, degs[trend + 2], 64, col, bg);
}

// ---------------------------------------------------------------
// Pantallas
// ---------------------------------------------------------------
// Las fuentes internas son ASCII: quitar tildes y eñes.
String ascii(const String& in) {
  String o;
  for (size_t i = 0; i < in.length(); i++) {
    uint8_t c = in[i];
    if (c < 0x80) { o += (char)c; continue; }
    if ((c == 0xC3 || c == 0xC2) && i + 1 < in.length()) {
      uint8_t d = in[++i];
      if (c == 0xC2) { if (d == 0xB0) o += 'o'; continue; }  // ° ; ¿ ¡ se omiten
      const char* from = "\xA1\xA9\xAD\xB3\xBA\xB1\xBC\x81\x89\x8D\x93\x9A\x91\x9C";
      const char* to = "aeiounuAEIOUNU";
      const char* f = strchr(from, (char)d);
      if (f) o += to[f - from];
      continue;
    }
  }
  return o;
}

void centerText(const String& raw, int y, int font, uint16_t col, uint16_t bg) {
  String s = ascii(raw);
  tft.setTextFont(font);
  // si no cabe, bajar a una fuente más chica
  while (font > 1 && tft.textWidth(s) > tft.width() - 8) {
    font = (font == 4) ? 2 : 1;
    tft.setTextFont(font);
  }
  tft.setTextColor(col, bg);
  tft.setTextDatum(TC_DATUM);
  tft.drawString(s, tft.width() / 2, y);
}

void drawMessageScreen(const String& title, const String& l1, const String& l2 = "", const String& l3 = "") {
  tft.fillScreen(C_BG());
  centerText("GlucoVista", 14, 4, rgb(61, 220, 151), C_BG());
  centerText(title, 64, 4, C_TEXT(), C_BG());
  centerText(l1, 112, 2, C_MUTED(), C_BG());
  if (l2.length()) centerText(l2, 136, 2, C_MUTED(), C_BG());
  if (l3.length()) centerText(l3, 160, 2, C_MUTED(), C_BG());
  centerText("v" FW_VERSION, 218, 1, C_MUTED(), C_BG());
}

String clockText() {
  if (!timeValid()) return "--:--";
  struct tm t;
  time_t now = time(nullptr);
  localtime_r(&now, &t);
  char b[6];
  snprintf(b, sizeof(b), "%02d:%02d", t.tm_hour, t.tm_min);
  return String(b);
}

void drawReadingScreen() {
  long ago = minutesAgo();
  bool fresh = rd.ok && ago >= 0 && ago <= cfg.stale;
  bool hadValue = rd.ok && rd.mgdl > 0;

  // Mismo criterio visual que la app: dato viejo = número gris tachado
  uint16_t bg = C_BG(), fg, muted = C_MUTED();
  const char* label = "SIN DATOS";
  if (fresh) fg = rangeColor(rd.mgdl, &label);
  else fg = C_OLD();
  tft.fillScreen(bg);

  // Barra superior: paciente y hora
  String who = cfg.name.length() ? cfg.name : rd.patient;
  tft.setTextFont(4);
  tft.setTextColor(C_TEXT(), bg);
  tft.setTextDatum(TL_DATUM);
  tft.drawString(ascii(who).substring(0, 15), 8, 6);
  tft.setTextDatum(TR_DATUM);
  tft.drawString(clockText(), tft.width() - 8, 6);

  // Valor y flecha
  String val = (fresh || hadValue) ? String(rd.mgdl) : String("---");
  int vw = textWidth7(val);
  bool showArrow = fresh && rd.trend != 99;
  int total = vw + (showArrow ? DIG_GAP + ARROW_W : 0);
  int x = (tft.width() - total) / 2;
  int y = 46;
  draw7(val, x, y, fg);
  if (showArrow) drawTrend(x + vw + DIG_GAP + ARROW_W / 2, y + DIG_H / 2, rd.trend, fg, bg);
  if (!fresh && hadValue) {
    // tachado diagonal sobre el valor viejo
    tft.drawWideLine(x - 6, y + DIG_H + 4, x + vw + 6, y - 4, 8, C_TEXT(), bg);
  }

  // Línea inferior
  String bottom;
  if (fresh) {
    bottom = String(label) + "  -  " + (ago <= 0 ? String("ahora") : "hace " + String(ago) + " min");
  } else if (!timeValid()) {
    bottom = "Sincronizando hora...";
  } else if (hadValue && ago > 0) {
    bottom = "Sin datos recientes - hace " + String(ago) + " min";
  } else if (rd.error.length()) {
    bottom = rd.error;
  } else {
    bottom = "Sin datos recientes";
  }
  centerText(bottom, 192, 4, fresh ? fg : C_TEXT(), bg);
  if (!fresh && rd.error.length() && hadValue) centerText(rd.error, 222, 1, muted, bg);
  else centerText(fresh ? "mg/dL" : "", 222, 1, muted, bg);

  lastDrawnMinute = (int)(time(nullptr) / 60);
}

// ---------------------------------------------------------------
// Portal de configuración
// ---------------------------------------------------------------
String apName() {
  uint64_t mac = ESP.getEfuseMac();
  char b[24];
  snprintf(b, sizeof(b), "GlucoVista-%04X", (uint16_t)(mac >> 32));
  return String(b);
}

String scannedOptions;

String opt(const String& v, const String& label, const String& cur) {
  return "<option value=\"" + v + "\"" + (v == cur ? " selected" : "") + ">" + label + "</option>";
}

void handleRoot() {
  String h;
  h.reserve(7000);
  h += F("<!doctype html><html lang=es><head><meta charset=utf-8>"
         "<meta name=viewport content='width=device-width,initial-scale=1'>"
         "<title>GlucoVista</title><style>"
         "body{font-family:system-ui,sans-serif;background:#070a12;color:#e2e8f0;margin:0;padding:16px}"
         "h1{color:#10b981;font-size:22px}fieldset{border:1px solid #334155;border-radius:12px;margin:0 0 14px;padding:10px 12px}"
         "legend{color:#34d399;font-weight:700}label{display:block;margin:8px 0 3px;font-size:14px}"
         "input,select{width:100%;box-sizing:border-box;padding:10px;border-radius:8px;border:1px solid #475569;background:#111827;color:#f8fafc;font-size:16px}"
         ".row{display:flex;gap:8px}.row>div{flex:1}.chk{display:flex;gap:8px;align-items:center;margin-top:8px}.chk input{width:auto}"
         "button{width:100%;padding:14px;border:0;border-radius:10px;background:#10b981;color:#04130d;font-size:17px;font-weight:800}"
         "small{color:#94a3b8}</style></head><body><h1>GlucoVista</h1>"
         "<form method=post action=/save>");

  h += F("<fieldset><legend>WiFi de tu casa</legend><label>Red</label><input name=ssid list=nets required value=\"");
  h += htmlEscape(cfg.ssid);
  h += F("\"><datalist id=nets>");
  h += scannedOptions;
  h += F("</datalist><label>Clave WiFi</label><input name=wpass type=password placeholder='");
  h += cfg.wpass.length() ? F("(sin cambios)") : F("");
  h += F("'><small>Solo redes de 2,4 GHz.</small></fieldset>");

  h += F("<fieldset><legend>Origen de datos</legend><select name=src id=src onchange=sw()>");
  h += opt("llu", "LibreLinkUp (FreeStyle Libre)", cfg.src);
  h += opt("ns", "Nightscout", cfg.src);
  h += F("</select><div id=llu><label>Correo LibreLinkUp (cuenta seguidor)</label><input name=email type=email value=\"");
  h += htmlEscape(cfg.email);
  h += F("\"><label>Clave LibreLinkUp</label><input name=lpass type=password placeholder='");
  h += cfg.lpass.length() ? F("(sin cambios)") : F("");
  h += F("'><label>Región</label><select name=region>");
  const char* regs[][2] = {{"global", "Automática / Global"}, {"la", "Latinoamérica"}, {"us", "EE.UU."}, {"eu", "Europa"},
                           {"eu2", "Europa 2"}, {"de", "Alemania"}, {"fr", "Francia"}, {"ca", "Canadá"},
                           {"au", "Australia"}, {"ap", "Asia-Pacífico"}, {"ae", "Emiratos"}, {"jp", "Japón"}};
  for (auto& r : regs) h += opt(r[0], r[1], cfg.region);
  h += F("</select></div><div id=ns><label>URL de Nightscout</label><input name=nsurl placeholder='https://mi-sitio.ejemplo.com' value=\"");
  h += htmlEscape(cfg.nsurl);
  h += F("\"><label>Token (opcional)</label><input name=nstoken value=\"");
  h += htmlEscape(cfg.nstoken);
  h += F("\"></div></fieldset>");

  h += F("<fieldset><legend>Pantalla</legend><label>Nombre a mostrar</label><input name=name maxlength=16 value=\"");
  h += htmlEscape(cfg.name);
  h += F("\"><label>Zona horaria</label><select name=tz>");
  const char* tzs[][2] = {{"<-04>4<-03>,M9.1.6/24,M4.1.6/24", "Chile continental"},
                          {"<-03>3", "Argentina / Uruguay / Chile (Magallanes)"},
                          {"<-05>5", "Colombia / Perú / Ecuador"},
                          {"CST6", "México (centro)"},
                          {"<-04>4", "Bolivia / Venezuela"},
                          {"CET-1CEST,M3.5.0,M10.5.0/3", "España (península)"},
                          {"EST5EDT,M3.2.0,M11.1.0", "EE.UU. Este"},
                          {"PST8PDT,M3.2.0,M11.1.0", "EE.UU. Pacífico"},
                          {"UTC0", "UTC"}};
  for (auto& z : tzs) h += opt(z[0], z[1], cfg.tz);
  h += F("</select><div class=row><div><label>Urgente baja</label><input name=ulow type=number value=");
  h += cfg.ulow;
  h += F("></div><div><label>Baja</label><input name=low type=number value=");
  h += cfg.low;
  h += F("></div></div><div class=row><div><label>Alta</label><input name=high type=number value=");
  h += cfg.high;
  h += F("></div><div><label>Urgente alta</label><input name=uhigh type=number value=");
  h += cfg.uhigh;
  h += F("></div></div><label>Minutos sin datos para marcar la lectura como antigua</label><input name=stale type=number min=1 max=60 value=");
  h += cfg.stale;
  h += F("><div class=chk><input type=checkbox name=flip id=flip");
  h += cfg.flip ? " checked" : "";
  h += F("><label for=flip>Girar pantalla 180°</label></div><div class=chk><input type=checkbox name=invert id=invert");
  h += cfg.invert ? " checked" : "";
  h += F("><label for=invert>Invertir colores (si se ve en negativo)</label></div><div class=chk><input type=checkbox name=swaprb id=swaprb");
  h += cfg.swapRB ? " checked" : "";
  h += F("><label for=swaprb>Intercambiar rojo/azul (si el verde se ve bien pero el rojo sale azul)</label></div></fieldset>"
         "<button>Guardar y reiniciar</button></form>"
         "<p><small>Herramienta secundaria de visualización. No es un dispositivo médico; no tomes decisiones de dosis con ella.</small></p>"
         "<script>function sw(){var l=document.getElementById('src').value=='llu';"
         "document.getElementById('llu').style.display=l?'':'none';document.getElementById('ns').style.display=l?'none':''}sw()</script>"
         "</body></html>");
  server.send(200, "text/html; charset=utf-8", h);
}

void handleSave() {
  prefs.begin("gv", false);
  auto putS = [](const char* key, const String& v) { prefs.putString(key, v); };
  putS("ssid", server.arg("ssid"));
  if (server.arg("wpass").length()) putS("wpass", server.arg("wpass"));
  putS("src", server.arg("src") == "ns" ? "ns" : "llu");
  putS("email", server.arg("email"));
  if (server.arg("lpass").length()) putS("lpass", server.arg("lpass"));
  putS("region", server.arg("region"));
  putS("nsurl", server.arg("nsurl"));
  putS("nstoken", server.arg("nstoken"));
  putS("name", server.arg("name"));
  putS("tz", server.arg("tz"));
  prefs.putInt("ulow", constrain(server.arg("ulow").toInt(), 30, 150));
  prefs.putInt("low", constrain(server.arg("low").toInt(), 40, 200));
  prefs.putInt("high", constrain(server.arg("high").toInt(), 100, 400));
  prefs.putInt("uhigh", constrain(server.arg("uhigh").toInt(), 120, 500));
  prefs.putInt("stale", constrain(server.arg("stale").toInt(), 1, 60));
  prefs.putBool("flip", server.hasArg("flip"));
  prefs.putBool("invert", server.hasArg("invert"));
  prefs.putBool("swaprb", server.hasArg("swaprb"));
  prefs.end();
  server.send(200, "text/html; charset=utf-8",
              F("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                "<body style='font-family:system-ui;background:#070a12;color:#e2e8f0;padding:24px'>"
                "<h2 style='color:#10b981'>Guardado</h2><p>GlucoVista se reinicia y se conecta a tu WiFi.</p></body>"));
  delay(1500);
  ESP.restart();
}

void runPortal() {
  drawMessageScreen("Configuración", "1) Conéctate a la red WiFi:", apName() + "  (clave: " AP_PASSWORD ")",
                    "2) Abre http://192.168.4.1");
  WiFi.disconnect(true);
  WiFi.mode(WIFI_AP_STA);
  int n = WiFi.scanNetworks();
  scannedOptions = "";
  for (int i = 0; i < n && i < 20; i++) scannedOptions += "<option value=\"" + htmlEscape(WiFi.SSID(i)) + "\">";
  WiFi.softAP(apName().c_str(), AP_PASSWORD);
  delay(200);
  dns.start(53, "*", WiFi.softAPIP());
  server.on("/", HTTP_GET, handleRoot);
  server.on("/save", HTTP_POST, handleSave);
  server.onNotFound([]() {
    server.sendHeader("Location", "http://192.168.4.1/", true);
    server.send(302, "text/plain", "");
  });
  server.begin();

  unsigned long started = millis();
  while (true) {
    dns.processNextRequest();
    server.handleClient();
    // Si ya estaba configurado y nadie entra en 10 min, reintentar con lo guardado.
    if (cfg.ssid.length() && millis() - started > 10UL * 60UL * 1000UL && WiFi.softAPgetStationNum() == 0) ESP.restart();
    delay(5);
  }
}

// ---------------------------------------------------------------
// Entrada: toque o botón BOOT
// ---------------------------------------------------------------
bool pressed() {
  return digitalRead(BOOT_BTN) == LOW || (ts.tirqTouched() && ts.touched());
}

// Devuelve: 0 nada, 1 toque corto, 2 pulsación larga
int checkPress() {
  if (!pressed()) return 0;
  unsigned long t0 = millis();
  bool warned = false;
  while (pressed()) {
    if (!warned && millis() - t0 > 1500) {
      warned = true;
      setBacklightFull();
      drawMessageScreen("Mantén presionado...", "para abrir la configuración");
    }
    if (millis() - t0 > LONG_PRESS_MS) {
      drawMessageScreen("Suelta para configurar", "");
      while (pressed()) delay(20);
      return 2;
    }
    delay(20);
  }
  if (warned) return 3;  // soltó antes de tiempo: redibujar
  return 1;
}


// ---------------------------------------------------------------
// WiFi / tiempo
// ---------------------------------------------------------------
bool connectWiFi(unsigned long timeoutMs) {
  WiFi.mode(WIFI_STA);
  WiFi.setHostname("glucovista");
  WiFi.begin(cfg.ssid.c_str(), cfg.wpass.c_str());
  unsigned long t0 = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - t0 < timeoutMs) {
    if (checkPress() == 2) runPortal();
    delay(100);
  }
  return WiFi.status() == WL_CONNECTED;
}

void doFetch() {
  bool ok = (cfg.src == "ns") ? fetchNS() : fetchLLU();
  if (ok) rd.ok = true;   // si falla, se conserva la última lectura válida hasta que quede antigua
  if (ok) lastSuccessMs = millis();
  lastFetchMs = millis();
}

// ---------------------------------------------------------------
// setup / loop
// ---------------------------------------------------------------
void setup() {
  Serial.begin(115200);
  pinMode(BOOT_BTN, INPUT_PULLUP);
  pinMode(LED_R, OUTPUT); pinMode(LED_G, OUTPUT); pinMode(LED_B, OUTPUT);
  digitalWrite(LED_R, HIGH); digitalWrite(LED_G, HIGH); digitalWrite(LED_B, HIGH);  // LED RGB apagado

  loadConfig();

  tft.init();
  tft.setRotation(cfg.flip ? 3 : 1);
  tft.invertDisplay(cfg.invert);
  tft.fillScreen(TFT_BLACK);

  ledcSetup(BL_CHANNEL, 5000, 8);
  ledcAttachPin(BL_PIN, BL_CHANNEL);
  setBacklightFull();

  touchSPI.begin(XPT_CLK, XPT_MISO, XPT_MOSI, XPT_CS);
  ts.begin(touchSPI);

  if (cfg.ssid == "") runPortal();

  drawMessageScreen("Conectando WiFi", cfg.ssid, "", "Mantén la pantalla 4 s para configurar");
  while (!connectWiFi(20000)) {
    drawMessageScreen("Sin WiFi", "No pude conectar a " + cfg.ssid, "Reintento en 30 s",
                      "Mantén la pantalla 4 s para configurar");
    unsigned long t0 = millis();
    while (millis() - t0 < 30000) {
      if (checkPress() == 2) runPortal();
      delay(50);
    }
  }

  drawMessageScreen("Sincronizando hora", WiFi.localIP().toString());
  configTzTime(cfg.tz.c_str(), "pool.ntp.org", "time.google.com", "time.cloudflare.com");
  for (int i = 0; i < 100 && !timeValid(); i++) delay(100);

  drawMessageScreen("Leyendo glucosa", cfg.src == "ns" ? "Nightscout" : "LibreLinkUp");
  lastSuccessMs = millis();
  doFetch();
  setBacklight();
  drawReadingScreen();
}

void loop() {
  int p = checkPress();
  if (p == 2) runPortal();
  if (p == 1) { cfg.night = !cfg.night; saveNight(); setBacklight(); }
  if (p == 3) { setBacklight(); drawReadingScreen(); }

  if (WiFi.status() != WL_CONNECTED) {
    static unsigned long lastRetry = 0;
    if (millis() - lastRetry > 15000) { lastRetry = millis(); WiFi.reconnect(); }
  }

  if (millis() - lastFetchMs >= FETCH_EVERY_MS) {
    if (WiFi.status() == WL_CONNECTED) doFetch();
    else { rd.error = "Sin WiFi"; lastFetchMs = millis(); }
    drawReadingScreen();
  } else if ((int)(time(nullptr) / 60) != lastDrawnMinute) {
    drawReadingScreen();  // actualizar reloj y "hace X min"
  }

  if (millis() - lastSuccessMs > REBOOT_NO_DATA_MS) ESP.restart();
  delay(30);
}
