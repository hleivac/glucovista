/*
 * GlucoVista para ESP32 "Cheap Yellow Display" (ESP32-2432S028R)
 * -----------------------------------------------------------------
 * Monitor de glucosa de velador: lee LibreLinkUp o Nightscout por WiFi
 * y muestra el valor gigante, la flecha de tendencia, el delta y la antigüedad; además el día
 * del sensor (LibreLinkUp) y el IOB, COB, reservorio y batería de la bomba (Nightscout).
 *
 * - Primera vez: crea la red WiFi "GlucoVista-XXXX" con una clave propia de
 *   cada placa (se genera al primer arranque y se muestra en la pantalla).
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
#include <nvs_flash.h>
#include <math.h>
#include <time.h>
#include "cert_bundle.h"

#define FW_VERSION "1.1.0"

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
#define BEEP_PIN  26        // conector del parlante (amplificador de la placa)

#define BL_CHANNEL   0
#define BEEP_CHANNEL 2      // canal LEDC distinto del de la luz de fondo
#define BL_DAY       255
#define BL_NIGHT     18

#define FETCH_EVERY_MS    60000UL
#define FETCH_BUDGET_MS   25000UL   // plazo total de una consulta (todas sus peticiones)
#define LONG_PRESS_MS     4000UL
#define REBOOT_NO_DATA_MS (30UL * 60UL * 1000UL)
#define NODATA_BEEP_MS    (5UL * 60UL * 1000UL)

TFT_eSPI tft;
SPIClass touchSPI(VSPI);
XPT2046_Touchscreen ts(XPT_CS, XPT_IRQ);
Preferences prefs;           // solo desde la tarea principal
WebServer server(80);
DNSServer dns;

// ---------------------------------------------------------------
// >>> PURAS: funciones sin dependencias de Arduino (solo C estándar).
// tests/extraer_y_probar.sh copia este bloque tal cual y lo prueba en el host.
// ---------------------------------------------------------------
#define FUTURE_TOL_S 600            // una lectura más de 10 min en el futuro no es confiable

// Días desde 1970-01-01 (gregoriano proléptico). 64 bits: sin desborde en 2038.
int64_t daysFromCivil(int y, int m, int d) {
  y -= m <= 2;
  int64_t era = (y >= 0 ? y : y - 399) / 400;
  int64_t yoe = y - era * 400;
  int64_t doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1;
  int64_t doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
  return era * 146097 + doe - 719468;
}

int daysInMonth(int y, int m) {
  static const int dm[12] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
  if (m == 2 && ((y % 4 == 0 && y % 100 != 0) || y % 400 == 0)) return 29;
  return dm[m - 1];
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
  if (mo < 1 || mo > 12 || y < 2000 || y > 2100 || d < 1 || d > daysInMonth(y, mo) || mi < 0 || mi > 59 || se < 0 || se > 59) return 0;
  char a = toupper((unsigned char)ap[0]);
  if (a == 'A' || a == 'P') {
    if (h < 1 || h > 12) return 0;
    if (h == 12) h = 0;
    if (a == 'P') h += 12;
  } else if (h < 0 || h > 23) {
    return 0;
  }
  if (utc) return (time_t)(daysFromCivil(y, mo, d) * 86400 + h * 3600 + mi * 60 + se);
  struct tm t = {};
  t.tm_year = y - 1900; t.tm_mon = mo - 1; t.tm_mday = d;
  t.tm_hour = h; t.tm_min = mi; t.tm_sec = se; t.tm_isdst = -1;
  time_t r = mktime(&t);   // usa la zona horaria configurada (configTzTime)
  return r < 0 ? 0 : r;
}

// Hora de una medición de LibreLinkUp (0 = no confiable):
// FactoryTimestamp (UTC) manda; si también viene Timestamp, la diferencia debe ser un desfase
// horario posible (-12..+14 h, múltiplos de 15 min ± 2 min). Timestamp solo si falta
// FactoryTimestamp y nunca en el futuro: un error de zona solo puede envejecer la lectura.
time_t lluTimeOf(const char* fac, const char* loc, time_t now) {
  if (fac && *fac) {
    time_t t = parseLluTime(fac, true);
    if (!t) return 0;
    time_t l = (loc && *loc) ? parseLluTime(loc, true) : 0;
    if (l) {
      long long d = (long long)l - (long long)t;
      if (d < -12LL * 3600 || d > 14LL * 3600) return 0;
      long long r = ((d % 900) + 900) % 900;
      if (r > 120 && r < 780) return 0;
    }
    return t;
  }
  time_t t = parseLluTime(loc, false);
  if (!t) return 0;
  if (now > 1700000000 && t > now) return 0;
  return t;
}

// Minutos desde la lectura (piso). -1 si no hay hora o está más de 10 min en el futuro.
long minutesAgoAt(time_t ts, time_t now) {
  if (ts <= 0) return -1;
  long long d = (long long)now - (long long)ts;
  if (d < -FUTURE_TOL_S) return -1;
  if (d < 0) d = 0;
  return (long)(d / 60);
}

// Vigente: con hora, no más de 10 min en el futuro y no más de staleMin minutos (al segundo, como la app).
bool freshAt(time_t ts, time_t now, int staleMin) {
  if (ts <= 0) return false;
  long long d = (long long)now - (long long)ts;
  return d >= -FUTURE_TOL_S && d <= (long long)staleMin * 60;
}

// Valor de glucosa usable (NaN da false: comparación en positivo).
bool validGlucose(double v) { return v >= 10.0 && v <= 700.0; }

bool inList(const char* v, const char* const* list, int n) {
  if (!v) return false;
  for (int i = 0; i < n; i++) if (!strcmp(v, list[i])) return true;
  return false;
}

// Región que devuelve LibreLinkUp al redirigir: ^[a-z0-9]{2,5}$ (siempre queda en *.libreview.io).
bool regionTokenOk(const char* r) {
  size_t n = r ? strlen(r) : 0;
  if (n < 2 || n > 5) return false;
  for (size_t i = 0; i < n; i++) if (!((r[i] >= 'a' && r[i] <= 'z') || (r[i] >= '0' && r[i] <= '9'))) return false;
  return true;
}

// minimumVersion: ^[0-9][0-9.]{0,15}$
bool versionOk(const char* v) {
  size_t n = v ? strlen(v) : 0;
  if (n < 1 || n > 16 || !(v[0] >= '0' && v[0] <= '9')) return false;
  for (size_t i = 1; i < n; i++) if (!((v[i] >= '0' && v[i] <= '9') || v[i] == '.')) return false;
  return true;
}

// ¿Host de la red local? (igual que RedSegura.esLocal de la app)
bool isLocalHost(const char* host) {
  if (!host || !*host) return false;
  char h[64];
  size_t n = strlen(host);
  if (n >= sizeof(h)) return false;
  for (size_t i = 0; i <= n; i++) h[i] = (char)tolower((unsigned char)host[i]);
  if (!strcmp(h, "localhost")) return true;
  if (n > 6 && !strcmp(h + n - 6, ".local")) return true;
  if (strchr(h, ':')) {
    return !strcmp(h, "::1") || !strncmp(h, "fc", 2) || !strncmp(h, "fd", 2) || !strncmp(h, "fe8", 3)
        || !strncmp(h, "fe9", 3) || !strncmp(h, "fea", 3) || !strncmp(h, "feb", 3);
  }
  int a, b, c, d;
  char extra;
  if (sscanf(h, "%d.%d.%d.%d%c", &a, &b, &c, &d, &extra) == 4) {
    for (const char* p = h; *p; p++) if (!(*p == '.' || (*p >= '0' && *p <= '9'))) return false;
    if (a < 0 || a > 255 || b < 0 || b > 255 || c < 0 || c > 255 || d < 0 || d > 255) return false;
    return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31) || (a == 169 && b == 254);
  }
  return strchr(h, '.') == NULL;   // nombre de la red local sin dominio
}

// Normaliza la dirección de Nightscout como la app: agrega https:// si falta, quita "/" finales,
// host en minúsculas con solo [a-z0-9.-[]:] y ruta sin espacios, "?" ni "#". false si no sirve.
bool nsNormalize(const char* in, char* out, size_t cap) {
  if (!in || !out || cap < 16) return false;
  while (*in == ' ' || *in == '\t') in++;
  size_t n = strlen(in);
  while (n && (in[n - 1] == ' ' || in[n - 1] == '\t')) n--;
  if (!n || n > 200) return false;
  char buf[256];
  size_t k = 0;
  bool http = n >= 7 && !strncasecmp(in, "http://", 7);
  bool https = n >= 8 && !strncasecmp(in, "https://", 8);
  const char* rest = in;
  size_t rn = n;
  if (http) { strcpy(buf, "http://"); k = 7; rest += 7; rn -= 7; }
  else if (https) { strcpy(buf, "https://"); k = 8; rest += 8; rn -= 8; }
  else { strcpy(buf, "https://"); k = 8; }
  size_t hostStart = k;
  size_t i = 0;
  for (; i < rn && rest[i] != '/'; i++) {
    char c = (char)tolower((unsigned char)rest[i]);
    if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == '[' || c == ']' || c == ':')) return false;
    buf[k++] = c;
  }
  if (k == hostStart) return false;
  for (; i < rn; i++) {
    char c = rest[i];
    if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '?' || c == '#' || (unsigned char)c < 0x20) return false;
    buf[k++] = c;
  }
  while (k > hostStart && buf[k - 1] == '/') k--;
  buf[k] = 0;
  if (k + 1 > cap) return false;
  strcpy(out, buf);
  return true;
}

// Host (sin puerto ni corchetes) de una URL ya normalizada.
void nsHost(const char* norm, char* host, size_t cap) {
  const char* p = strstr(norm, "://");
  p = p ? p + 3 : norm;
  size_t n = 0;
  while (p[n] && p[n] != '/') n++;
  char h[128];
  if (n >= sizeof(h)) n = sizeof(h) - 1;
  memcpy(h, p, n); h[n] = 0;
  char* s = h;
  if (s[0] == '[') { s++; char* e = strchr(s, ']'); if (e) *e = 0; }
  else { char* c = strrchr(s, ':'); if (c) *c = 0; }
  strncpy(host, s, cap - 1); host[cap - 1] = 0;
}

// true si la URL normalizada es http:// hacia fuera de la red local.
bool httpPublic(const char* norm) {
  if (strncmp(norm, "http://", 7)) return false;
  char h[128];
  nsHost(norm, h, sizeof(h));
  return !isLocalHost(h);
}

// Rangos coherentes: urgente baja < baja < alta < urgente alta, dentro de lo permitido.
bool rangesOk(int ul, int l, int h, int uh) {
  return ul >= 30 && ul <= 150 && l >= 40 && l <= 200 && h >= 100 && h <= 400 && uh >= 120 && uh <= 500
      && ul < l && l < h && h < uh;
}

// Campo numérico del portal: true solo si es un entero completo dentro de [mn, mx].
bool parseIntField(const char* s, int mn, int mx, int* out) {
  if (!s) return false;
  while (*s == ' ') s++;
  if (!*s) return false;
  char* end;
  long v = strtol(s, &end, 10);
  while (*end == ' ') end++;
  if (*end || v < mn || v > mx) return false;
  *out = (int)v;
  return true;
}

// Minutos automáticos para el dato viejo, como la app: Nightscout suele recibir un dato cada 5 min
// y tarda en subirlo (con 5 el valor se pondría gris antes de cada lectura nueva); LibreLinkUp, uno por minuto.
int staleDefault(bool ns) { return ns ? 10 : 5; }

// Valor guardado (0 = automático) -> minutos efectivos.
int staleEffective(int saved, bool ns) { return (saved >= 1 && saved <= 60) ? saved : staleDefault(ns); }

// Campo del portal -> valor a guardar. Vacío = 0 (automático); un número elegido se respeta tal cual. false si no es válido.
bool parseStaleField(const char* s, int* out) {
  if (!s) return false;
  while (*s == ' ') s++;
  if (!*s) { *out = 0; return true; }
  int v;
  if (!parseIntField(s, 1, 60, &v)) return false;
  *out = v;
  return true;
}

// Nightscout: índice de la entrada más nueva con valor válido y fecha confiable
// (no más de 10 min en el futuro si el reloj es válido). -1 si ninguna.
int pickNewestNs(const double* dateMs, const double* sgv, int n, time_t now, bool timeOk) {
  int best = -1;
  for (int i = 0; i < n; i++) {
    if (!validGlucose(sgv[i]) || !(dateMs[i] >= 1e11)) continue;
    double t = dateMs[i] / 1000.0;
    if (timeOk && t > (double)now + FUTURE_TOL_S) continue;   // del futuro: no tapa a las reales
    if (best < 0 || dateMs[i] > dateMs[best]) best = i;
  }
  return best;
}

// Clave del punto de acceso: 10 caracteres sin ambigüedades (sin 0/O, 1/l/I).
void makeApPassword(uint32_t (*rnd)(void), char* out) {
  static const char A[] = "abcdefghijkmnpqrstuvwxyz23456789";
  for (int i = 0; i < 10; i++) out[i] = A[rnd() % 32];
  out[10] = 0;
}

// ---- Datos extra (mismas reglas que la app) ----
#define SENSOR_MAX_S (30L * 86400L)   // un sensor no dura más de 30 días
#define PUMP_MAX_S   1800             // estado de la bomba: solo de los últimos 30 min

// En [mn, mx] (NaN da false: comparación en positivo).
bool inRangeD(double v, double mn, double mx) { return v >= mn && v <= mx; }

// Delta en mg/dL cada 5 min: contra la lectura de hace 2,5 a 10 min más cercana a 5 min.
// tS = epoch en segundos, mg = valores (NaN o <= 0 se ignoran). false si no hay con qué comparar
// o si el cambio no es creíble (más de 100 mg/dL en 5 min).
bool deltaFrom(const double* tS, const double* mg, int n, double t0, double mg0, int* out) {
  int best = -1;
  double target = t0 - 300;
  for (int i = 0; i < n; i++) {
    double dt = t0 - tS[i];
    if (!(dt >= 150 && dt <= 600) || !validGlucose(mg[i])) continue;
    if (best < 0 || fabs(tS[i] - target) < fabs(tS[best] - target)) best = i;
  }
  if (best < 0 || !validGlucose(mg0)) return false;
  double d = (mg0 - mg[best]) * 300.0 / (t0 - tS[best]);
  if (!(fabs(d) <= 100)) return false;
  *out = (int)lround(d);
  return true;
}

// Inicio del sensor de LibreLinkUp (sensor.a, en segundos; por si acaso también en ms).
// 0 si falta, está más de 10 min en el futuro o tiene más de 30 días.
time_t sensorStartValid(double a, time_t now) {
  if (!(a > 0)) return 0;
  if (a > 100000000000.0) a /= 1000.0;
  long long t = (long long)a;
  if (t > (long long)now + FUTURE_TOL_S || (long long)now - t > SENSOR_MAX_S) return 0;
  return (time_t)t;
}

// Día del sensor (1 = primer día). 0 si no hay inicio o el reloj no lo alcanza.
int sensorDay(time_t start, time_t now) {
  if (start <= 0 || now < start) return 0;
  return (int)((now - start) / 86400) + 1;
}

// Estado de la bomba vigente: de los últimos 30 min y no más de 10 min en el futuro.
bool pumpFresh(time_t at, time_t now) {
  if (at <= 0) return false;
  long long d = (long long)now - (long long)at;
  return d >= -FUTURE_TOL_S && d <= PUMP_MAX_S;
}

static bool digitsAt(const char* s, int n, int* out) {
  int v = 0;
  for (int i = 0; i < n; i++) {
    if (s[i] < '0' || s[i] > '9') return false;
    v = v * 10 + (s[i] - '0');
  }
  *out = v;
  return true;
}

// ISO 8601 de Nightscout ("2026-11-19T23:05:00.000Z" o con desfase ±hh:mm / ±hhmm) a epoch UTC.
// Sin zona se toma como UTC. 0 si no se puede leer.
time_t isoUtc(const char* s) {
  if (!s) return 0;
  int y, mo, d, h, mi, se;
  if (strlen(s) < 19 || s[4] != '-' || s[7] != '-' || s[10] != 'T' || s[13] != ':' || s[16] != ':') return 0;
  if (!digitsAt(s, 4, &y) || !digitsAt(s + 5, 2, &mo) || !digitsAt(s + 8, 2, &d) ||
      !digitsAt(s + 11, 2, &h) || !digitsAt(s + 14, 2, &mi) || !digitsAt(s + 17, 2, &se)) return 0;
  if (mo < 1 || mo > 12 || d < 1 || d > daysInMonth(y, mo) || h > 23 || mi > 59 || se > 59) return 0;
  const char* p = s + 19;
  if (*p == '.') { p++; if (*p < '0' || *p > '9') return 0; while (*p >= '0' && *p <= '9') p++; }
  long off = 0;
  if (*p == 'Z') p++;
  else if (*p == '+' || *p == '-') {
    int oh, om;
    const char* q = p + 1;
    if (!digitsAt(q, 2, &oh)) return 0;
    q += 2;
    if (*q == ':') q++;
    if (!digitsAt(q, 2, &om)) return 0;
    off = (oh * 3600L + om * 60L) * (*p == '+' ? 1 : -1);
    p = q + 2;
  }
  if (*p) return 0;
  return (time_t)(daysFromCivil(y, mo, d) * 86400 + h * 3600 + mi * 60 + se - off);
}

// Número con hasta `dec` decimales, sin ceros sobrantes y con coma decimal ("1,35", "2", "-0,5").
void numShort(double v, int dec, char* out, size_t cap) {
  snprintf(out, cap, "%.*f", dec, v);
  char* dot = strchr(out, '.');
  if (dot) {
    char* e = out + strlen(out) - 1;
    while (e > dot && *e == '0') *e-- = 0;
    if (e == dot) *e = 0;
    else *dot = ',';
  }
  if (!strcmp(out, "-0")) strcpy(out, "0");
}
// <<< PURAS

// ---------------------------------------------------------------
// Configuración guardada
// ---------------------------------------------------------------
struct Config {
  String ssid, wpass;
  String src;            // "llu" | "ns"
  String email, lpass, region;
  String nsurl, nstoken;
  String name, tz;
  String appass;         // clave del punto de acceso del portal (propia de cada placa)
  int ulow, low, high, uhigh;
  int staleCfg;          // minutos elegidos para dato viejo; 0 = automático según la fuente
  int stale;             // minutos efectivos (staleEffective)
  bool invert, swapRB, flip, night, beep;
} cfg;

// Listas blancas del portal (lo que se guarda solo puede ser uno de estos valores).
static const char* const REGIONS[] = {"global", "la", "us", "eu", "eu2", "de", "fr", "ca", "au", "ap", "ae", "jp"};
static const char* const REGION_NAMES[] = {"Automática / Global", "Latinoamérica", "EE.UU.", "Europa", "Europa 2", "Alemania",
                                           "Francia", "Canadá", "Australia", "Asia-Pacífico", "Emiratos", "Japón"};
#define N_REGIONS 12
static const char* const TZS[] = {"<-04>4<-03>,M9.1.6/24,M4.1.6/24", "<-03>3", "<-05>5", "CST6", "<-04>4",
                                  "CET-1CEST,M3.5.0,M10.5.0/3", "EST5EDT,M3.2.0,M11.1.0", "PST8PDT,M3.2.0,M11.1.0", "UTC0"};
static const char* const TZ_NAMES[] = {"Chile continental", "Argentina / Uruguay / Chile (Magallanes)", "Colombia / Perú / Ecuador",
                                       "México (centro)", "Bolivia / Venezuela", "España (península)", "EE.UU. Este",
                                       "EE.UU. Pacífico", "UTC"};
#define N_TZS 9

uint32_t hwRandom() { return esp_random(); }

void loadConfig() {
  prefs.begin("gv", false);
  cfg.ssid    = prefs.getString("ssid", "");
  cfg.wpass   = prefs.getString("wpass", "");
  cfg.src     = prefs.getString("src", "llu");
  cfg.email   = prefs.getString("email", "");
  cfg.lpass   = prefs.getString("lpass", "");
  cfg.region  = prefs.getString("region", "global");
  cfg.nsurl   = prefs.getString("nsurl", "");
  cfg.nstoken = prefs.getString("nstoken", "");
  cfg.name    = prefs.getString("name", "GlucoVista");
  cfg.tz      = prefs.getString("tz", TZS[0]);
  cfg.ulow    = prefs.getInt("ulow", 55);
  cfg.low     = prefs.getInt("low", 70);
  cfg.high    = prefs.getInt("high", 180);
  cfg.uhigh   = prefs.getInt("uhigh", 250);
  // "stale2" (0 = automático). Un "stale" guardado hasta la 2.5.0 se respeta tal cual (también un 5);
  // solo una placa sin nada guardado queda en automático.
  if (prefs.isKey("stale2")) cfg.staleCfg = prefs.getInt("stale2", 0);
  else cfg.staleCfg = prefs.getInt("stale", 0);
  cfg.invert  = prefs.getBool("invert", false);
  cfg.swapRB  = prefs.getBool("swaprb", false);
  cfg.flip    = prefs.getBool("flip", false);
  cfg.night   = prefs.getBool("night", false);
  cfg.beep    = prefs.getBool("beep", false);
  cfg.appass  = prefs.getString("appass", "");
  if (cfg.appass.length() < 10) {          // primer arranque: clave aleatoria propia de esta placa
    char p[11];
    makeApPassword(hwRandom, p);
    cfg.appass = p;
    prefs.putString("appass", cfg.appass);
  }
  prefs.end();
  // Valores guardados por versiones anteriores sin validar: se corrigen al cargar.
  if (!inList(cfg.region.c_str(), REGIONS, N_REGIONS)) cfg.region = "global";
  if (!inList(cfg.tz.c_str(), TZS, N_TZS)) cfg.tz = TZS[0];
  if (cfg.src != "ns") cfg.src = "llu";
  if (!rangesOk(cfg.ulow, cfg.low, cfg.high, cfg.uhigh)) { cfg.ulow = 55; cfg.low = 70; cfg.high = 180; cfg.uhigh = 250; }
  if (cfg.staleCfg < 1 || cfg.staleCfg > 60) cfg.staleCfg = 0;
  cfg.stale = staleEffective(cfg.staleCfg, cfg.src == "ns");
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
  // Datos extra (NaN / 0 / -1 = no hay)
  bool   hasDelta = false;
  int    delta = 0;               // mg/dL cada 5 min
  time_t sensorStart = 0;         // LibreLinkUp: inicio del sensor
  float  iob = NAN, cob = NAN, reservoir = NAN;   // Nightscout (bomba / lazo)
  int    pumpBattery = -1;
  time_t pumpAt = 0;              // hora del estado de bomba más nuevo usado
};
Reading rd;                     // lo que se muestra (protegido por rdLock)
Reading rn;                     // copia de trabajo de la tarea de red
SemaphoreHandle_t rdLock;
TaskHandle_t netTask = nullptr;
volatile bool netBusy = false;
volatile bool netDone = false;
volatile unsigned long lastSuccessMs = 0;

unsigned long lastFetchMs = 0;
int lastDrawnMinute = -1;
int lastDrawnFresh = -1;
unsigned long lastFreshCheck = 0;

Reading snapshot() {
  xSemaphoreTake(rdLock, portMAX_DELAY);
  Reading r = rd;
  xSemaphoreGive(rdLock);
  return r;
}

void setError(const String& e) {
  xSemaphoreTake(rdLock, portMAX_DELAY);
  rd.error = e;
  xSemaphoreGive(rdLock);
}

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

long minutesAgoOf(const Reading& r) {
  if (!timeValid()) return -1;
  return minutesAgoAt(r.ts, time(nullptr));
}

bool isFresh(const Reading& r) {
  return r.ok && timeValid() && validGlucose(r.mgdl) && freshAt(r.ts, time(nullptr), cfg.stale);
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
    else if (c == '\'') o += "&#39;";
    else o += c;
  }
  return o;
}

// ---------------------------------------------------------------
// RED: LibreLinkUp y Nightscout
// ---------------------------------------------------------------
// Contrato:
//   bool fetchLLU();   // LibreLinkUp con cfg.email / cfg.lpass / cfg.region
//   bool fetchNS();    // Nightscout con cfg.nsurl / cfg.nstoken
// Se ejecutan en la tarea de red (gv-red) sobre la copia de trabajo `rn`:
// En éxito: llenar rn.mgdl (mg/dL), rn.trend (-3..3, o 99 si se desconoce),
//           rn.ts (epoch UTC en segundos de la lectura), rn.patient (opcional),
//           rn.error = "" y devolver true.
// En error: rn.error = mensaje corto en español y devolver false SIN tocar
//           el valor anterior (se conserva la última lectura válida).
// La pantalla se redibuja en la tarea principal, independiente de la red: aunque una
// consulta quede colgada, el valor pasa a «sin datos recientes» a tiempo.

#include "mbedtls/md.h"

#define LLU_DEFAULT_VERSION "4.16.0"
#define LLU_MAX_STEPS 4
#define HTTP_TIMEOUT_MS 10000

// Sesión de LibreLinkUp en RAM (se reutiliza hasta que vence o el servidor la rechaza).
String lluToken, lluAccount, lluServer, lluVersion, lluOwner;
long long lluExpires = 0;
unsigned long fetchDeadline = 0;   // millis() en que vence la consulta en curso

bool budgetLeft() { return (long)(fetchDeadline - millis()) > 0; }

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

// region ya validada (lista blanca del portal o ^[a-z0-9]{2,5}$ de la redirección).
String lluServerFor(const String& region) {
  if (region == "" || region == "global" || region == "auto") return "https://api.libreview.io";
  return "https://api-" + region + ".libreview.io";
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

// Flujo con plazo total: si el servidor gotea, la lectura del JSON termina al vencer el plazo.
class DeadlineStream : public Stream {
 public:
  DeadlineStream(WiFiClient& c) : c_(c) { setTimeout(50); }
  int available() override { return c_.available(); }
  int read() override {
    while (true) {
      if (!budgetLeft()) return -1;
      if (c_.available() > 0) return c_.read();
      if (!c_.connected()) return -1;
      delay(2);
    }
  }
  int peek() override { return c_.peek(); }
  size_t write(uint8_t) override { return 0; }
 private:
  WiFiClient& c_;
};

// kind: 0 = Nightscout, 1 = LibreLinkUp sin sesión, 2 = LibreLinkUp con sesión.
// Devuelve el código HTTP (<= 0 si no hubo conexión). doc queda nulo si la respuesta no es JSON.
int httpJson(const char* method, const String& url, const String& body, int kind,
             JsonDocument& doc, JsonDocument& filter, String& err) {
  doc.clear();
  if (!budgetLeft()) { err = "El servidor tardo demasiado"; return -1; }
  bool tls = url.startsWith("https://");
  WiFiClientSecure secure;
  WiFiClient plain;
  if (tls) {
    secure.setCACertBundle(x509_crt_bundle);   // certificados raíz: validación real
    secure.setTimeout(HTTP_TIMEOUT_MS / 1000);
    secure.setHandshakeTimeout(HTTP_TIMEOUT_MS / 1000);   // por defecto serían 120 s
  }
  HTTPClient http;
  http.useHTTP10(true);          // sin "chunked": se puede leer el flujo directo con ArduinoJson
  http.setReuse(false);
  http.setTimeout(HTTP_TIMEOUT_MS);
  http.setConnectTimeout(HTTP_TIMEOUT_MS);
  http.setFollowRedirects(HTTPC_DISABLE_FOLLOW_REDIRECTS);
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
    err = !budgetLeft() ? "El servidor tardo demasiado" : tls ? "Sin conexion segura al servidor" : "Sin conexion al servidor";
    http.end();
    return code;
  }
  WiFiClient* c = http.getStreamPtr();
  DeserializationError e = DeserializationError::IncompleteInput;
  if (c) {
    DeadlineStream ds(*c);
    e = deserializeJson(doc, ds, DeserializationOption::Filter(filter), DeserializationOption::NestingLimit(20));
  }
  http.end();
  if (e) doc.clear();
  if (e && !budgetLeft()) { err = "El servidor tardo demasiado"; return -1; }
  return code;
}

// Número finito de un campo JSON (texto como "NaN" o ausente -> NAN).
double jsonNum(JsonVariant v) {
  if (!v.is<double>()) return NAN;
  double d = v.as<double>();
  return isfinite(d) ? d : NAN;
}

bool lluLogin() {
  if (lluVersion == "") {
    Preferences p;                       // instancia propia: esta tarea no comparte `prefs`
    p.begin("gv", true);
    lluVersion = p.getString("lluver", LLU_DEFAULT_VERSION);
    p.end();
    if (!versionOk(lluVersion.c_str())) lluVersion = LLU_DEFAULT_VERSION;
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
    if (code <= 0) { rn.error = err; return false; }
    if (code == 429) { rn.error = "LibreLinkUp: espera unos minutos"; return false; }
    if (doc.isNull()) { rn.error = "LibreLinkUp: respuesta HTTP " + String(code); return false; }
    int status = doc["status"] | -1;
    JsonVariant data = doc["data"];
    String minv = data["minimumVersion"] | "";
    minv.trim();
    if (minv.length() && minv != lluVersion) {
      if (!versionOk(minv.c_str())) { rn.error = "LibreLinkUp: version invalida"; return false; }
      lluVersion = minv;                 // repetir con la versión mínima y recordarla
      Preferences p;
      p.begin("gv", false);
      p.putString("lluver", lluVersion);
      p.end();
      continue;
    }
    if (data["redirect"] | false) {
      String reg = data["region"] | "";
      reg.trim();
      reg.toLowerCase();
      if (!regionTokenOk(reg.c_str())) { rn.error = "LibreLinkUp: region invalida"; return false; }
      server = lluServerFor(reg);      // repetir contra el servidor regional (siempre *.libreview.io)
      continue;
    }
    if (status == 4) { rn.error = "Acepta terminos en app LibreLinkUp"; return false; }
    String tok = data["authTicket"]["token"] | "";
    if (tok == "") {
      rn.error = code >= 500 ? "LibreLinkUp no responde" : "LibreLinkUp: correo o clave mal";
      return false;
    }
    String uid = data["user"]["id"] | "";
    if (uid == "") { rn.error = "LibreLinkUp: ingreso incompleto"; return false; }
    lluToken = tok;
    lluExpires = data["authTicket"]["expires"].as<long long>();
    if (lluExpires > 100000000000LL) lluExpires /= 1000;
    lluAccount = sha256Hex(uid);       // Account-Id = SHA-256 hex minúscula de user.id
    lluServer = server;
    return true;
  }
  rn.error = "LibreLinkUp: demasiadas redirecciones";
  return false;
}

bool lluSessionOk() {
  if (lluToken == "" || lluOwner != cfg.email + "|" + cfg.region) return false;
  if (!timeValid() || lluExpires <= 0) return true;
  return lluExpires - 300 > (long long)time(nullptr);
}

// Últimas lecturas vistas de LibreLinkUp (connections trae solo la actual): para el delta.
#define LLU_HIST 12
double lluHistT[LLU_HIST], lluHistV[LLU_HIST];   // 0 = vacío
String lluHistOwner;

void lluRemember(time_t ts, int mg) {
  String owner = cfg.email + "|" + cfg.region;
  if (owner != lluHistOwner) {                     // otra cuenta: no mezclar historiales
    for (int i = 0; i < LLU_HIST; i++) lluHistT[i] = lluHistV[i] = 0;
    lluHistOwner = owner;
  }
  int slot = 0;
  for (int i = 0; i < LLU_HIST; i++) {
    if (lluHistT[i] == (double)ts) return;        // ya está
    if (lluHistT[i] < lluHistT[slot]) slot = i;    // el más viejo (o vacío) se reemplaza
  }
  lluHistT[slot] = (double)ts;
  lluHistV[slot] = mg;
}

// 1 = lectura ok, 0 = error (rn.error), -1 = sesión rechazada (401/403)
int lluReadConnections() {
  JsonDocument filter;
  filter["status"] = true;
  JsonObject f0 = filter["data"][0].to<JsonObject>();
  f0["firstName"] = true;
  f0["lastName"] = true;
  f0["sensor"]["a"] = true;
  JsonObject gm = f0["glucoseMeasurement"].to<JsonObject>();
  gm["ValueInMgPerDl"] = true;
  gm["Value"] = true;
  gm["TrendArrow"] = true;
  gm["FactoryTimestamp"] = true;
  gm["Timestamp"] = true;
  JsonDocument doc;
  String err;
  int code = httpJson("GET", lluServer + "/llu/connections", "", 2, doc, filter, err);
  if (code <= 0) { rn.error = err; return 0; }
  if (code == 401 || code == 403) return -1;
  if (code == 429) { rn.error = "LibreLinkUp: espera unos minutos"; return 0; }
  if (doc.isNull()) { rn.error = "LibreLinkUp: respuesta HTTP " + String(code); return 0; }
  int status = doc["status"] | 0;
  if (status == 4) { rn.error = "Acepta terminos en app LibreLinkUp"; return 0; }
  if (status != 0) { rn.error = "LibreLinkUp: error " + String(status); return 0; }
  JsonArray list = doc["data"].as<JsonArray>();
  if (list.isNull() || list.size() == 0) { rn.error = "La cuenta no sigue a ningun paciente"; return 0; }
  JsonObject chosen;
  for (JsonObject c : list) {
    if (c["glucoseMeasurement"].is<JsonObject>()) { chosen = c; break; }  // primero CON medición
  }
  if (chosen.isNull()) { rn.error = "Paciente sin mediciones"; return 0; }
  JsonObject m = chosen["glucoseMeasurement"];
  double v = jsonNum(m["ValueInMgPerDl"]);
  if (!(v > 0)) {
    double raw = jsonNum(m["Value"]);
    v = (raw > 0 && raw < 35) ? raw * 18.0182 : raw;   // < 35 = mmol/L
  }
  if (!validGlucose(v)) { rn.error = "Lectura sin valor valido"; return 0; }
  int mg = (int)lround(v);
  time_t ts = lluTimeOf(m["FactoryTimestamp"] | "", m["Timestamp"] | "", time(nullptr));
  if (!ts) { rn.error = "Hora de lectura ilegible"; return 0; }   // nunca suponer "ahora"
  rn.mgdl = mg;
  rn.trend = lluTrend(m["TrendArrow"] | 0);
  rn.ts = ts;
  rn.sensorStart = sensorStartValid(jsonNum(chosen["sensor"]["a"]), time(nullptr));
  lluRemember(ts, mg);
  rn.hasDelta = deltaFrom(lluHistT, lluHistV, LLU_HIST, (double)ts, mg, &rn.delta);
  String fn = chosen["firstName"] | "", ln = chosen["lastName"] | "";
  rn.patient = fn + " " + ln;
  rn.patient.trim();
  rn.error = "";
  return 1;
}

bool fetchLLU() {
  if (cfg.email == "" || cfg.lpass == "") { rn.error = "Falta configurar LibreLinkUp"; return false; }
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
    if (r == -1) { lluToken = ""; rn.error = "LibreLinkUp rechazo la sesion"; return false; }
  }
  return r == 1;
}

#define NS_COUNT 10
#define DS_COUNT 6

static float dsNum(JsonVariant v, double mn, double mx) {
  double d = jsonNum(v);
  return inRangeD(d, mn, mx) ? (float)d : NAN;
}

// Estado de la bomba y del lazo (Loop, AAPS/OpenAPS, Medtronic por CareLink): IOB, COB, reservorio
// y batería, del registro más nuevo al más viejo, el primero que traiga cada dato. Mismas reglas
// que la app. openaps.iob en forma de lista (rigs OpenAPS antiguos) no se lee: ocuparía mucha memoria.
void fetchDeviceStatus(const char* base) {
  rn.iob = rn.cob = rn.reservoir = NAN;
  rn.pumpBattery = -1;
  rn.pumpAt = 0;
  if (!timeValid()) return;           // sin hora no se puede saber si el estado es reciente
  String url = String(base) + "/api/v1/devicestatus.json?count=" + String(DS_COUNT);
  if (cfg.nstoken.length()) url += "&token=" + urlEncode(cfg.nstoken);
  JsonDocument filter;
  JsonObject f = filter[0].to<JsonObject>();
  f["created_at"] = true;
  f["date"] = true;
  f["mills"] = true;
  f["loop"]["iob"]["iob"] = true;
  f["loop"]["cob"]["cob"] = true;
  f["openaps"]["iob"]["iob"] = true;
  f["openaps"]["suggested"]["COB"] = true;
  f["openaps"]["enacted"]["COB"] = true;
  f["pump"]["iob"]["bolusiob"] = true;
  f["pump"]["iob"]["iob"] = true;
  f["pump"]["reservoir"] = true;
  f["pump"]["battery"]["percent"] = true;
  JsonDocument doc;
  String err;
  if (httpJson("GET", url, "", 0, doc, filter, err) != 200) return;
  JsonArray list = doc.as<JsonArray>();
  if (list.isNull()) return;
  time_t now = time(nullptr);
  for (JsonObject e : list) {
    time_t t = isoUtc(e["created_at"] | "");
    if (!t) {
      double ms = jsonNum(e["date"]);
      if (!(ms > 0)) ms = jsonNum(e["mills"]);
      if (ms >= 1e11) t = (time_t)(ms / 1000.0);
    }
    if (!t || !pumpFresh(t, now)) continue;
    bool any = false;
    if (isnan(rn.iob)) {
      double v = jsonNum(e["loop"]["iob"]["iob"]);
      if (isnan(v)) v = jsonNum(e["openaps"]["iob"]["iob"]);
      if (isnan(v)) v = jsonNum(e["pump"]["iob"]["bolusiob"]);
      if (isnan(v)) v = jsonNum(e["pump"]["iob"]["iob"]);
      rn.iob = inRangeD(v, -10, 60) ? (float)v : NAN;
      any |= !isnan(rn.iob);
    }
    if (isnan(rn.cob)) {
      double v = jsonNum(e["loop"]["cob"]["cob"]);
      if (isnan(v)) v = jsonNum(e["openaps"]["suggested"]["COB"]);
      if (isnan(v)) v = jsonNum(e["openaps"]["enacted"]["COB"]);
      rn.cob = inRangeD(v, 0, 600) ? (float)v : NAN;
      any |= !isnan(rn.cob);
    }
    if (isnan(rn.reservoir)) {
      rn.reservoir = dsNum(e["pump"]["reservoir"], 0, 1000);
      any |= !isnan(rn.reservoir);
    }
    if (rn.pumpBattery < 0) {
      float b = dsNum(e["pump"]["battery"]["percent"], 0, 100);
      if (!isnan(b)) { rn.pumpBattery = (int)lroundf(b); any = true; }
    }
    if (any && t > rn.pumpAt) rn.pumpAt = t;
  }
}

bool fetchNS() {
  char base[256];
  if (!nsNormalize(cfg.nsurl.c_str(), base, sizeof(base))) { rn.error = "URL de Nightscout invalida"; return false; }
  if (cfg.nstoken.length() && httpPublic(base)) { rn.error = "Token solo por https o red local"; return false; }
  String url = String(base) + "/api/v1/entries/sgv.json?count=" + String(NS_COUNT);
  if (cfg.nstoken.length()) url += "&token=" + urlEncode(cfg.nstoken);
  JsonDocument filter;
  filter[0]["sgv"] = true;
  filter[0]["date"] = true;
  filter[0]["direction"] = true;
  JsonDocument doc;
  String err;
  int code = httpJson("GET", url, "", 0, doc, filter, err);
  if (code <= 0) { rn.error = err; return false; }
  if (code == 401 || code == 403) { rn.error = "Nightscout: token rechazado"; return false; }
  if (code == 404) { rn.error = "Nightscout: direccion incorrecta"; return false; }
  if (code != 200) { rn.error = "Nightscout: HTTP " + String(code); return false; }
  JsonArray a = doc.as<JsonArray>();
  if (a.isNull() || a.size() == 0) { rn.error = "Nightscout sin lecturas"; return false; }
  double dates[NS_COUNT], sgvs[NS_COUNT];
  int n = 0;
  for (JsonObject e : a) {
    if (n >= NS_COUNT) break;
    dates[n] = jsonNum(e["date"]);
    sgvs[n] = jsonNum(e["sgv"]);
    n++;
  }
  int i = pickNewestNs(dates, sgvs, n, time(nullptr), timeValid());
  if (i < 0) { rn.error = "Nightscout: sin lectura valida"; return false; }
  rn.mgdl = (int)lround(sgvs[i]);
  rn.trend = nsTrend(a[i]["direction"] | "");
  rn.ts = (time_t)(dates[i] / 1000.0);
  rn.patient = "";
  rn.error = "";
  double secs[NS_COUNT];
  for (int k = 0; k < n; k++) secs[k] = dates[k] / 1000.0;
  rn.hasDelta = deltaFrom(secs, sgvs, n, dates[i] / 1000.0, sgvs[i], &rn.delta);
  rn.sensorStart = 0;
  fetchDeviceStatus(base);           // opcional: si falla, la glucosa se muestra igual
  return true;
}

// Tarea de red: espera el aviso de la tarea principal, consulta y publica el resultado.
void netLoop(void*) {
  for (;;) {
    ulTaskNotifyTake(pdTRUE, portMAX_DELAY);
    netBusy = true;
    fetchDeadline = millis() + FETCH_BUDGET_MS;
    rn = snapshot();
    bool ok = (cfg.src == "ns") ? fetchNS() : fetchLLU();
    xSemaphoreTake(rdLock, portMAX_DELAY);
    if (ok) {
      rd = rn;
      rd.ok = true;
      lastSuccessMs = millis();
    } else {
      rd.error = rn.error;            // se conserva la última lectura válida hasta que quede antigua
    }
    xSemaphoreGive(rdLock);
    netBusy = false;
    netDone = true;
  }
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

// Línea de datos extra bajo el valor (IOB, COB, reservorio, batería, día del sensor), cada uno
// con su color: ámbar si conviene atenderlo. Los de la bomba solo si son de los últimos 30 min.
// false si no hay ninguno.
#define EXTRA_MAX 5
bool drawExtras(const Reading& r, int y, uint16_t bg) {
  String txt[EXTRA_MAX];
  bool warn[EXTRA_MAX];
  int n = 0;
  char b[16];
  time_t now = time(nullptr);
  bool pump = timeValid() && pumpFresh(r.pumpAt, now);
  if (pump && !isnan(r.iob)) { numShort(r.iob, 2, b, sizeof(b)); txt[n] = String("IOB ") + b + "U"; warn[n++] = false; }
  if (pump && !isnan(r.cob)) { txt[n] = "COB " + String((int)lroundf(r.cob)) + "g"; warn[n++] = false; }
  if (pump && !isnan(r.reservoir)) { txt[n] = "Res " + String((int)lroundf(r.reservoir)) + "U"; warn[n++] = r.reservoir < 20; }
  if (pump && r.pumpBattery >= 0) {
    txt[n] = String(isnan(r.reservoir) ? "Bomba " : "Bat ") + r.pumpBattery + "%";
    warn[n++] = r.pumpBattery <= 20;
  }
  int day = timeValid() ? sensorDay(r.sensorStart, now) : 0;
  if (day > 0) { txt[n] = "Sensor dia " + String(day); warn[n++] = day >= 14; }
  if (!n) return false;
  // Fuente 2 si cabe; si no, la 1; si aún no cabe, se quita el COB (lo menos urgente).
  int font = 2, gap = 12, total = 0;
  for (int pass = 0; pass < 3; pass++) {
    tft.setTextFont(font);
    total = 0;
    for (int i = 0; i < n; i++) total += tft.textWidth(txt[i]) + (i ? gap : 0);
    if (total <= tft.width() - 8) break;
    if (font == 2) { font = 1; gap = 8; continue; }
    for (int i = 0; i < n; i++) if (txt[i].startsWith("COB")) {
      for (int k = i; k + 1 < n; k++) { txt[k] = txt[k + 1]; warn[k] = warn[k + 1]; }
      n--;
      break;
    }
  }
  int x = (tft.width() - total) / 2;
  tft.setTextDatum(TL_DATUM);
  for (int i = 0; i < n; i++) {
    tft.setTextColor(warn[i] ? rgb(255, 216, 107) : C_MUTED(), bg);
    tft.drawString(txt[i], x, y);
    x += tft.textWidth(txt[i]) + gap;
  }
  return true;
}

void drawReadingScreen() {
  Reading r = snapshot();
  long ago = minutesAgoOf(r);
  bool fresh = isFresh(r);
  bool hadValue = r.ok && validGlucose(r.mgdl);

  // Mismo criterio visual que la app: dato viejo = número gris tachado
  uint16_t bg = C_BG(), fg, muted = C_MUTED();
  const char* label = "SIN DATOS";
  if (fresh) fg = rangeColor(r.mgdl, &label);
  else fg = C_OLD();
  tft.fillScreen(bg);

  // Barra superior: paciente y hora
  String who = cfg.name.length() ? cfg.name : r.patient;
  tft.setTextFont(4);
  tft.setTextColor(C_TEXT(), bg);
  tft.setTextDatum(TL_DATUM);
  tft.drawString(ascii(who).substring(0, 15), 8, 6);
  tft.setTextDatum(TR_DATUM);
  tft.drawString(clockText(), tft.width() - 8, 6);

  // Valor y flecha
  String val = hadValue ? String(r.mgdl) : String("---");
  int vw = textWidth7(val);
  bool showArrow = fresh && r.trend != 99;
  bool showDelta = fresh && r.hasDelta;      // bajo la flecha, como en la app
  int total = vw + ((showArrow || showDelta) ? DIG_GAP + ARROW_W : 0);
  int x = (tft.width() - total) / 2;
  int y = 46;
  draw7(val, x, y, fg);
  int acx = x + vw + DIG_GAP + ARROW_W / 2;
  if (showArrow) drawTrend(acx, showDelta ? y + DIG_H / 2 - 14 : y + DIG_H / 2, r.trend, fg, bg);
  if (showDelta) {
    tft.setTextFont(4);
    tft.setTextColor(fg, bg);
    tft.setTextDatum(BC_DATUM);
    tft.drawString(String(r.delta < 0 ? "-" : "+") + String(abs(r.delta)), acx, y + DIG_H);
  }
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
  } else if (hadValue && ago < 0) {
    bottom = "Sin datos recientes - hora no valida";
  } else if (r.error.length()) {
    bottom = r.error;
  } else {
    bottom = "Sin datos recientes";
  }
  centerText(bottom, 192, 4, fresh ? fg : C_TEXT(), bg);
  if (!fresh && r.error.length() && hadValue) centerText(r.error, 222, 1, muted, bg);
  else if (!drawExtras(r, 222, bg)) centerText(fresh ? "mg/dL" : "", 222, 1, muted, bg);

  lastDrawnMinute = (int)(time(nullptr) / 60);
  lastDrawnFresh = fresh ? 1 : 0;
}

// ---------------------------------------------------------------
// Pitidos opcionales (GPIO 26, apagados por defecto)
// ---------------------------------------------------------------
// Herramienta secundaria: complementan, no reemplazan, las alarmas del sensor o de la app oficial.
unsigned long lastNoDataBeep = 0;

void tone2(int hz, int ms) {
  ledcWriteTone(BEEP_CHANNEL, hz);
  delay(ms);
  ledcWriteTone(BEEP_CHANNEL, 0);
}

void beepUrgentLow() { for (int i = 0; i < 3; i++) { tone2(2200, 150); delay(120); } }
void beepNoData() { tone2(880, 500); }

// Se llama tras cada consulta: urgente baja solo con un valor VIGENTE y válido;
// «sin datos» como máximo cada 5 min.
void beepAfterFetch() {
  if (!cfg.beep) return;
  Reading r = snapshot();
  if (isFresh(r)) {
    lastNoDataBeep = 0;
    if (r.mgdl <= cfg.ulow) beepUrgentLow();
    return;
  }
  if (!timeValid()) return;
  if (millis() - lastSuccessMs < (unsigned long)cfg.stale * 60000UL) return;   // aún no es «sin datos»
  if (lastNoDataBeep == 0 || millis() - lastNoDataBeep >= NODATA_BEEP_MS) {
    lastNoDataBeep = millis();
    beepNoData();
  }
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
  return "<option value=\"" + htmlEscape(v) + "\"" + (v == cur ? " selected" : "") + ">" + label + "</option>";
}

#define PORTAL_CSS "body{font-family:system-ui,sans-serif;background:#070a12;color:#e2e8f0;margin:0;padding:16px}" \
  "h1,h2{color:#10b981;font-size:22px}fieldset{border:1px solid #334155;border-radius:12px;margin:0 0 14px;padding:10px 12px}" \
  "legend{color:#34d399;font-weight:700}label{display:block;margin:8px 0 3px;font-size:14px}" \
  "input,select{width:100%;box-sizing:border-box;padding:10px;border-radius:8px;border:1px solid #475569;background:#111827;color:#f8fafc;font-size:16px}" \
  ".row{display:flex;gap:8px}.row>div{flex:1}.chk{display:flex;gap:8px;align-items:center;margin-top:8px}.chk input{width:auto}" \
  "button{width:100%;padding:14px;border:0;border-radius:10px;background:#10b981;color:#04130d;font-size:17px;font-weight:800}" \
  ".peligro{background:#7f1d1d;color:#fee2e2}.err{background:#7f1d1d;color:#fee2e2;padding:12px;border-radius:10px}small{color:#94a3b8}a{color:#34d399}"

void sendPage(int code, const String& title, const String& bodyHtml) {
  String h = F("<!doctype html><html lang=es><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>GlucoVista</title><style>" PORTAL_CSS "</style></head><body><h2>");
  h += title;
  h += F("</h2>");
  h += bodyHtml;
  h += F("</body></html>");
  server.sendHeader("Cache-Control", "no-store");
  server.send(code, "text/html; charset=utf-8", h);
}

void sendError(const String& msg) {
  sendPage(400, "No se guardó", "<p class=err>" + htmlEscape(msg) + "</p><p><a href=/>Volver al formulario</a> (no se cambió nada).</p>");
}

void handleRoot() {
  String h;
  h.reserve(8000);
  h += F("<!doctype html><html lang=es><head><meta charset=utf-8>"
         "<meta name=viewport content='width=device-width,initial-scale=1'>"
         "<title>GlucoVista</title><style>" PORTAL_CSS "</style></head><body><h1>GlucoVista</h1>"
         "<form method=post action=/save>");

  h += F("<fieldset><legend>WiFi de tu casa</legend><label>Red</label><input name=ssid list=nets required maxlength=32 value=\"");
  h += htmlEscape(cfg.ssid);
  h += F("\"><datalist id=nets>");
  h += scannedOptions;
  h += F("</datalist><label>Clave WiFi</label><input name=wpass type=password maxlength=63 autocomplete=off placeholder='");
  h += cfg.wpass.length() ? F("(sin cambios)") : F("");
  h += F("'><small>Solo redes de 2,4 GHz. Si cambias de red, escribe su clave.</small></fieldset>");

  h += F("<fieldset><legend>Origen de datos</legend><select name=src id=src onchange=sw()>");
  h += opt("llu", "LibreLinkUp (FreeStyle Libre)", cfg.src);
  h += opt("ns", "Nightscout", cfg.src);
  h += F("</select><div id=llu><label>Correo LibreLinkUp (cuenta seguidor)</label><input name=email type=email maxlength=120 value=\"");
  h += htmlEscape(cfg.email);
  h += F("\"><label>Clave LibreLinkUp</label><input name=lpass type=password maxlength=120 autocomplete=off placeholder='");
  h += cfg.lpass.length() ? F("(sin cambios)") : F("");
  h += F("'><label>Región</label><select name=region>");
  for (int i = 0; i < N_REGIONS; i++) h += opt(REGIONS[i], REGION_NAMES[i], cfg.region);
  h += F("</select><small>Si cambias el correo o la región, escribe la clave de nuevo.</small></div>"
         "<div id=ns><label>URL de Nightscout</label><input name=nsurl maxlength=200 placeholder='https://mi-sitio.ejemplo.com' value=\"");
  h += htmlEscape(cfg.nsurl);
  h += F("\"><label>Token (opcional)</label><input name=nstoken type=password maxlength=120 autocomplete=off placeholder='");
  h += cfg.nstoken.length() ? F("(sin cambios)") : F("");
  h += F("'>");
  if (cfg.nstoken.length()) h += F("<div class=chk><input type=checkbox name=clrtok id=clrtok><label for=clrtok>Borrar el token guardado</label></div>");
  h += F("<small>Si cambias la URL, escribe el token de nuevo. Con http:// el token solo se envía dentro de tu red local.</small></div></fieldset>");

  h += F("<fieldset><legend>Pantalla</legend><label>Nombre a mostrar</label><input name=name maxlength=16 value=\"");
  h += htmlEscape(cfg.name);
  h += F("\"><label>Zona horaria</label><select name=tz>");
  for (int i = 0; i < N_TZS; i++) h += opt(TZS[i], TZ_NAMES[i], cfg.tz);
  h += F("</select><div class=row><div><label>Urgente baja</label><input name=ulow type=number min=30 max=150 required value=");
  h += cfg.ulow;
  h += F("></div><div><label>Baja</label><input name=low type=number min=40 max=200 required value=");
  h += cfg.low;
  h += F("></div></div><div class=row><div><label>Alta</label><input name=high type=number min=100 max=400 required value=");
  h += cfg.high;
  h += F("></div><div><label>Urgente alta</label><input name=uhigh type=number min=120 max=500 required value=");
  h += cfg.uhigh;
  h += F("></div></div><label>Minutos sin datos para marcar la lectura como antigua</label><input name=stale type=number min=1 max=60 placeholder='Automático' value=\"");
  if (cfg.staleCfg) h += cfg.staleCfg;
  h += F("\"><small>Vacío = automático: 5 con LibreLinkUp y 10 con Nightscout (recibe un dato cada 5 min y tarda en subirlo).</small><div class=chk><input type=checkbox name=flip id=flip");
  h += cfg.flip ? " checked" : "";
  h += F("><label for=flip>Girar pantalla 180°</label></div><div class=chk><input type=checkbox name=invert id=invert");
  h += cfg.invert ? " checked" : "";
  h += F("><label for=invert>Invertir colores (si se ve en negativo)</label></div><div class=chk><input type=checkbox name=swaprb id=swaprb");
  h += cfg.swapRB ? " checked" : "";
  h += F("><label for=swaprb>Intercambiar rojo/azul (si el verde se ve bien pero el rojo sale azul)</label></div>"
         "<div class=chk><input type=checkbox name=beep id=beep");
  h += cfg.beep ? " checked" : "";
  h += F("><label for=beep>Pitidos (parlante en el conector SPEAK / GPIO 26): urgente baja y sin datos</label></div>"
         "<small>Los pitidos son un complemento: no reemplazan las alarmas del sensor ni de la app oficial.</small></fieldset>"
         "<button>Guardar y reiniciar</button></form>"
         "<form method=post action=/erase style='margin-top:18px'><fieldset><legend>Borrar todo</legend>"
         "<small>Borra de la placa la red WiFi, las cuentas, las claves y los ajustes, y vuelve a la configuración inicial con una clave de portal nueva.</small>"
         "<div class=chk><input type=checkbox name=ok id=okb required><label for=okb>Sí, quiero borrar todo</label></div>"
         "<button class=peligro>Borrar todo y reiniciar</button></fieldset></form>"
         "<p><small>Herramienta secundaria de visualización. No es un dispositivo médico; no tomes decisiones de dosis con ella.</small></p>"
         "<script>function sw(){var l=document.getElementById('src').value=='llu';"
         "document.getElementById('llu').style.display=l?'':'none';document.getElementById('ns').style.display=l?'none':''}sw()</script>"
         "</body></html>");
  server.sendHeader("Cache-Control", "no-store");
  server.send(200, "text/html; charset=utf-8", h);
}

String argTrim(const char* k, size_t maxLen) {
  String v = server.arg(k);
  v.trim();
  if (v.length() > maxLen) v = v.substring(0, maxLen);
  return v;
}

void handleSave() {
  // 1) Leer y validar TODO antes de guardar nada.
  String ssid = argTrim("ssid", 32);
  String wpass = server.arg("wpass");
  String src = server.arg("src");
  String email = argTrim("email", 120);
  String lpass = server.arg("lpass");
  String region = server.arg("region");
  String nsurlIn = argTrim("nsurl", 200);
  String nstoken = argTrim("nstoken", 120);
  String name = argTrim("name", 16);
  String tz = server.arg("tz");
  if (ssid == "") return sendError("Escribe el nombre de la red WiFi.");
  if (wpass.length() > 63 || lpass.length() > 120) return sendError("Clave demasiado larga.");
  if (src != "llu" && src != "ns") return sendError("Origen de datos desconocido.");
  if (!inList(region.c_str(), REGIONS, N_REGIONS)) return sendError("Región de LibreLinkUp desconocida.");
  if (!inList(tz.c_str(), TZS, N_TZS)) return sendError("Zona horaria desconocida.");

  int ulow = cfg.ulow, low = cfg.low, high = cfg.high, uhigh = cfg.uhigh, staleCfg = 0;
  // Vacío o no numérico: error (nunca se toma el mínimo por accidente).
  if (!parseIntField(server.arg("ulow").c_str(), 30, 150, &ulow) || !parseIntField(server.arg("low").c_str(), 40, 200, &low) ||
      !parseIntField(server.arg("high").c_str(), 100, 400, &high) || !parseIntField(server.arg("uhigh").c_str(), 120, 500, &uhigh)) {
    return sendError("Revisa los rangos: deben ser números enteros (urgente baja 30-150, baja 40-200, alta 100-400, urgente alta 120-500).");
  }
  if (!rangesOk(ulow, low, high, uhigh)) return sendError("Los rangos deben cumplir: urgente baja < baja < alta < urgente alta.");
  if (!parseStaleField(server.arg("stale").c_str(), &staleCfg)) return sendError("Los minutos para dato antiguo deben ser un número de 1 a 60, o vacío para el automático.");

  // Secretos: nunca se reutilizan para un destino distinto.
  String newWpass = wpass.length() ? wpass : (ssid == cfg.ssid ? cfg.wpass : String(""));   // red nueva sin clave = red abierta
  String newLpass = cfg.lpass;
  bool lluDest = !email.equalsIgnoreCase(cfg.email) || region != cfg.region;
  if (lpass.length()) newLpass = lpass;
  else if (lluDest) newLpass = "";
  if (src == "llu") {
    if (email.indexOf('@') < 1) return sendError("Escribe el correo de la cuenta seguidora de LibreLinkUp.");
    if (newLpass == "") return sendError(lluDest && cfg.lpass.length() ? "Cambiaste el correo o la región: escribe la clave de LibreLinkUp de nuevo."
                                                                        : "Escribe la clave de LibreLinkUp.");
  }
  char norm[256] = "";
  char oldNorm[256] = "";
  bool hayUrl = nsurlIn.length() > 0;
  if (hayUrl && !nsNormalize(nsurlIn.c_str(), norm, sizeof(norm))) return sendError("La URL de Nightscout no es válida.");
  if (src == "ns" && !hayUrl) return sendError("Escribe la URL de tu Nightscout.");
  bool oldOk = nsNormalize(cfg.nsurl.c_str(), oldNorm, sizeof(oldNorm));
  bool nsDest = !(hayUrl && oldOk && !strcmp(norm, oldNorm));
  String newTok = cfg.nstoken;
  if (server.hasArg("clrtok")) newTok = "";
  if (nstoken.length()) newTok = nstoken;
  else if (nsDest && cfg.nstoken.length() && !server.hasArg("clrtok")) {
    if (src == "ns") return sendError("Cambiaste la URL de Nightscout: escribe el token de nuevo (o marca «Borrar el token guardado» si tu sitio no lo usa).");
    newTok = "";
  }
  if (src == "ns" && newTok.length() && httpPublic(norm)) {
    return sendError("Por seguridad, el token solo se envía por https:// o por http:// dentro de tu red local (192.168.x.x, 10.x.x.x, .local).");
  }

  // 2) Guardar.
  prefs.begin("gv", false);
  prefs.putString("ssid", ssid);
  prefs.putString("wpass", newWpass);
  prefs.putString("src", src);
  prefs.putString("email", email);
  prefs.putString("lpass", newLpass);
  prefs.putString("region", region);
  prefs.putString("nsurl", hayUrl ? String(norm) : String(""));
  prefs.putString("nstoken", newTok);
  prefs.putString("name", name);
  prefs.putString("tz", tz);
  prefs.putInt("ulow", ulow);
  prefs.putInt("low", low);
  prefs.putInt("high", high);
  prefs.putInt("uhigh", uhigh);
  prefs.putInt("stale2", staleCfg);
  prefs.remove("stale");
  prefs.putBool("flip", server.hasArg("flip"));
  prefs.putBool("invert", server.hasArg("invert"));
  prefs.putBool("swaprb", server.hasArg("swaprb"));
  prefs.putBool("beep", server.hasArg("beep"));
  prefs.end();
  sendPage(200, "Guardado", "<p>GlucoVista se reinicia y se conecta a tu WiFi.</p>");
  delay(1500);
  ESP.restart();
}

// «Borrar todo»: borra la NVS completa (incluida la WiFi guardada por el sistema) y reinicia.
void handleErase() {
  if (!server.hasArg("ok")) return sendError("Marca la casilla para confirmar.");
  sendPage(200, "Borrado", "<p>Se borró todo. GlucoVista se reinicia con la configuración inicial.</p>");
  delay(1000);
  WiFi.disconnect(true, true);
  nvs_flash_erase();
  nvs_flash_init();
  ESP.restart();
}

void runPortal() {
  if (netTask) vTaskSuspend(netTask);   // sin consultas mientras se configura
  // Pantalla del portal: red y clave propias de esta placa (solo quien ve la pantalla puede entrar).
  tft.fillScreen(C_BG());
  centerText("Configuración", 10, 4, rgb(61, 220, 151), C_BG());
  centerText("1) Conéctate a la red WiFi:", 52, 2, C_MUTED(), C_BG());
  centerText(apName(), 72, 4, C_TEXT(), C_BG());
  centerText("Clave:", 110, 2, C_MUTED(), C_BG());
  centerText(cfg.appass, 130, 4, C_TEXT(), C_BG());
  centerText("2) Abre http://192.168.4.1", 172, 2, C_MUTED(), C_BG());
  centerText("v" FW_VERSION, 218, 1, C_MUTED(), C_BG());
  WiFi.disconnect(true);
  WiFi.mode(WIFI_AP_STA);
  int n = WiFi.scanNetworks();
  scannedOptions = "";
  for (int i = 0; i < n && i < 20; i++) scannedOptions += "<option value=\"" + htmlEscape(WiFi.SSID(i)) + "\">";
  WiFi.softAP(apName().c_str(), cfg.appass.c_str());
  delay(200);
  dns.start(53, "*", WiFi.softAPIP());
  server.on("/", HTTP_GET, handleRoot);
  server.on("/save", HTTP_POST, handleSave);
  server.on("/erase", HTTP_POST, handleErase);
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

// Pide una consulta a la tarea de red (no bloquea). false si ya hay una en curso.
bool requestFetch() {
  lastFetchMs = millis();
  if (netBusy || !netTask) return false;
  netBusy = true;
  xTaskNotifyGive(netTask);
  return true;
}

// ---------------------------------------------------------------
// setup / loop
// ---------------------------------------------------------------
void setup() {
  Serial.begin(115200);
  pinMode(BOOT_BTN, INPUT_PULLUP);
  pinMode(LED_R, OUTPUT); pinMode(LED_G, OUTPUT); pinMode(LED_B, OUTPUT);
  digitalWrite(LED_R, HIGH); digitalWrite(LED_G, HIGH); digitalWrite(LED_B, HIGH);  // LED RGB apagado
  rdLock = xSemaphoreCreateMutex();

  loadConfig();

  tft.init();
  tft.setRotation(cfg.flip ? 3 : 1);
  tft.invertDisplay(cfg.invert);
  tft.fillScreen(TFT_BLACK);

  ledcSetup(BL_CHANNEL, 5000, 8);
  ledcAttachPin(BL_PIN, BL_CHANNEL);
  setBacklightFull();
  if (cfg.beep) {
    ledcSetup(BEEP_CHANNEL, 2000, 8);
    ledcAttachPin(BEEP_PIN, BEEP_CHANNEL);
    ledcWriteTone(BEEP_CHANNEL, 0);
  }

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
  xTaskCreatePinnedToCore(netLoop, "gv-red", 16384, nullptr, 1, &netTask, 0);
  requestFetch();
  // Espera la primera lectura (como mucho el plazo de una consulta), atendiendo la pantalla.
  unsigned long t0 = millis();
  while (netBusy && millis() - t0 < FETCH_BUDGET_MS + 5000UL) {
    if (checkPress() == 2) runPortal();
    delay(50);
  }
  netDone = false;
  setBacklight();
  drawReadingScreen();
  beepAfterFetch();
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
    if (WiFi.status() == WL_CONNECTED) requestFetch();
    else { setError("Sin WiFi"); lastFetchMs = millis(); drawReadingScreen(); beepAfterFetch(); }
  }
  if (netDone) {
    netDone = false;
    drawReadingScreen();
    beepAfterFetch();
  } else if (millis() - lastFreshCheck >= 1000) {
    lastFreshCheck = millis();
    // reloj, "hace X min" y paso a «sin datos» al segundo, aunque la consulta esté colgada
    if ((int)(time(nullptr) / 60) != lastDrawnMinute || (isFresh(snapshot()) ? 1 : 0) != lastDrawnFresh) drawReadingScreen();
  }

  if (millis() - lastSuccessMs > REBOOT_NO_DATA_MS) ESP.restart();   // 30 min sin datos: reinicio (lado seguro)
  delay(30);
}
