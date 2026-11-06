# 独家音源 v7 — 网络接口文档（Java / Android 实现版）

> 本文档基于对 `lx-music-source-v7.js` 的反混淆分析，**所有签名公式均已用真实服务端逐位验证**。
> 参考实现用 Java（Android + OkHttp 4.x）编写，**五个签名参数全部纯算法可算，不依赖脚本执行**。
>
> 验证基线：真实抓包 `[3] request_88.lxmusic.中国_message.txt` / `[6] request_88.lxmusic.中国_message.txt`，
> 其中 `e` / `to` / `s2` / `s3` 均能逐位复现，且用复现的签名向服务端请求成功返回 `HTTP 200` + 有效播放地址。

---

## 0. 概览

| 项 | 值 |
|---|---|
| Base URL | `https://88.lxmusic.xn--fiqs8s`（`88.lxmusic.中国` 的 punycode） |
| 协议 | HTTPS |
| 方法 | `GET` |
| 鉴权 | URL 查询参数签名 |
| 请求头 | `Content-Type: application/json`<br>`User-Agent: lx-music-mobile/2.0.0`<br>`Accept: application/json` |

### 客户端常量（硬编码）

```java
static final String BASE_URL    = "https://88.lxmusic.xn--fiqs8s";
static final String SIGN_SALT   = "LxSrv@2026#Sig";
static final String FINGERPRINT = "42bc92aaf1a30247e40eab9523ca0713";
static final String VERSION     = "7";
```

> `apiKey: "lxmusic"` 虽然在脚本配置里出现，但**不参与任何签名计算**，Java 端无需使用。

### 接口清单

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | `/rconfig` | 拉取服务端配置（可选，返回内容不被使用） |
| GET | `/v4s/url/{source}/{id}/{quality}` | 获取音乐播放地址 |

---

## 1. 签名参数总览

| 参数 | 长度 | 计算方式 | Java 可算 |
|---|---|---|---|
| `e` | 32 hex | `md5(ts)` | ✅ |
| `to` | 22 hex | `hex(hex(ts) XOR md5(ts))` 逐字节 | ✅ |
| `fp` | 32 hex | 硬编码常量 | ✅ |
| `s2` | 32 hex | 路径签名，5 轮加盐 md5 | ✅ |
| `v` | `7` | 常量 | ✅ |
| `si` | 32 hex | `md5(P + h2)`，P 是 h1 的字节仿射变换 | ✅ |
| `s3` | 32 hex | 歌曲签名，4 次 md5 | ✅ |

**五个参数全部纯 Java 可算，无遗留项。**

---

## 2. `e` — 时间签名

```java
public static String signE(long ts) {
    return md5(String.valueOf(ts));   // ts 为 13 位毫秒
}
```

**验证**：`ts=1793326730071` → `391d23f7b059e185d719135ed7d862a9` ✓

---

## 3. `to` — 时间戳混淆令牌

```
to[i] = hex(ts).charAt(i) XOR md5(ts).byteAt(i)
```

注意参与异或的是 **`hex(ts)` 字符的 ASCII 码**（如 `'1'` = 0x31），不是数值 `1`。

```java
public static String genTo(long ts) {
    String hex = BigInteger.valueOf(ts).toString(16);   // 无补零
    String key = md5(String.valueOf(ts));
    StringBuilder out = new StringBuilder(hex.length() * 2);
    for (int i = 0; i < hex.length(); i++) {
        int nibbleChar = hex.charAt(i);                          // ASCII 码
        int keyByte = Integer.parseInt(key.substring(i * 2, i * 2 + 2), 16);
        out.append(String.format("%02x", (nibbleChar ^ keyByte) & 0xff));
    }
    return out.toString();
}
```

**关键性质**：输出长度恒为 `hex(ts).length() * 2`。
13 位毫秒时间戳 → `hex` 11 位 → `to` **恒为 22 位**。

| ts | hex(ts) | to | 长度 |
|---|---|---|---|
| `1` | `1` | `f5` | 2 |
| `1000` | `3e8` | `9ad282` | 6 |
| `1793326730071` | `1a18a9a4b57` | `087c12cfd16080b1b52c24` | 22 |

**验证**：`ts=1793326730071` → `087c12cfd16080b1b52c24` ✓

---

## 4. `s2` — 路径签名

```
canonical = path + "|" + ts + "|" + fingerprint + "|" + signSalt
```

`path` **不含查询串**，例如 `/v4s/url/kw/228908/128k`。

之后做 5 轮：`h = md5(h + salt)`，盐序列按端点区分：

| 端点 | 盐序列 |
|---|---|
| `/v4s/url/*` | `/L` → `vx` → `4S` → `sr` → `/v` |
| `/rconfig` | `/L` → `rx` → `cS` → `or` → `nv` |

```java
public static String signS2(String path, long ts, boolean isConfig) {
    String[] salts = isConfig
        ? new String[]{"/L", "rx", "cS", "or", "nv"}
        : new String[]{"/L", "vx", "4S", "sr", "/v"};
    String h = md5(path + "|" + ts + "|" + FINGERPRINT + "|" + SIGN_SALT);
    for (String salt : salts) h = md5(h + salt);
    return h;
}
```

**验证**：`path=/v4s/url/kw/228908/128k`, `ts=1793326730071` → `d6fb6a374c61df86a78824b04d96a1ef` ✓

---

## 5. `s3` — 歌曲签名

```
canonical = source + "|" + reverse(id) + "|" + quality + "|" + version
          + "|" + fingerprint + "|" + ts + "|" + signSalt
```

两个易错点：

1. **`id` 必须字符序反转**：`"228908"` → `"809822"`（路径里是正序）
2. **共 4 次 md5**：先 `md5(canonical)`，再叠加 **3 轮** `md5(prev + signSalt)`

```java
public static String signS3(String source, String id, String quality, long ts) {
    String idRev = new StringBuilder(id).reverse().toString();
    String canonical = source + "|" + idRev + "|" + quality + "|" + VERSION
                     + "|" + FINGERPRINT + "|" + ts + "|" + SIGN_SALT;
    String h = md5(canonical);
    for (int i = 0; i < 3; i++) h = md5(h + SIGN_SALT);
    return h;
}
```

**验证**：`kw / 228908 / 128k / 1793326730071` → `9e94e0e2933b5c7e1d027b14ceb8cf21` ✓

中间值（可用于排查）：

```
canonical = kw|809822|128k|7|42bc92aaf1a30247e40eab9523ca0713|1793326730071|LxSrv@2026#Sig
  → 3f5d315ff7bd117e8c90c30ef6eb2c9c   (md5(canonical))
  → 6ebde39b6c3a76888b1d8d01b7864943   (+salt)
  → 9c3245240eb7e6df4b34a7e60753f88a   (+salt)
  → 9e94e0e2933b5c7e1d027b14ceb8cf21   (+salt) = s3
```

---

## 6. `si` — 脚本完整性指纹（纯 Java 可算）

### 6.1 完整算法

```
h1  = md5( lowercase(script) + "Nd7Sk/2Mj9s/Vdk=" )
h2  = md5( uppercase(script) 的字符之间插入 U+200B )
k   = ((ts & 0xFF) + 0x2D) & 0xFF   (按 256 取模)
P[i] = (h1[i] + 1) * k mod 256      (对 h1 的 16 个字节逐个计算)
si  = md5( P + h2 )
```

关键点：

- `P` 是 `h1` 的**逐字节仿射变换**：`f(v) = (v+1) × k mod 256`
- `k` 只由 `ts` 的**最低字节**决定（偏移 `+0x2D`）—— 因此 `si` 只有 **256 个可能值**，按低字节循环
- `h1`、`h2` 只依赖脚本文本，是常量，可预计算缓存

```java
private static final String H1_SALT = "Nd7Sk/2Mj9s/Vdk=";
private static final char ZWSP = '​';

/** h2 的"之间"插入：n 个字符只插 n-1 个分隔符 */
static String h2(String script) {
    String up = script.toUpperCase();
    StringBuilder sb = new StringBuilder(up.length() * 2);
    for (int i = 0; i < up.length(); i++) {
        if (i > 0) sb.append(ZWSP);
        sb.append(up.charAt(i));
    }
    return md5(sb.toString());
}

static String p(String h1hex, long ts) {
    int k = (int) (((ts & 0xFF) + 0x2D) & 0xFF);
    StringBuilder sb = new StringBuilder(32);
    for (int i = 0; i < 32; i += 2) {
        int b = Integer.parseInt(h1hex.substring(i, i + 2), 16);
        sb.append(String.format("%02x", ((b + 1) * k) & 0xFF));
    }
    return sb.toString();
}

public static String si(String script, long ts) {
    return md5(p(md5(script.toLowerCase() + H1_SALT), ts) + h2(script));
}
```

### 6.2 常量版（推荐，无需脚本文件）

当前脚本固定，`h1` / `h2` 是常量，可直接硬编码：

```java
public final class LxSiConst {
    private static final String H1 = "978e0b04db2b0dddc41085b85ae4fb71";
    private static final String H2 = "72e3d795b46dbd5672e17bd57e905eb0";

    public static String si(long ts) {
        int k = (int) (((ts & 0xFF) + 0x2D) & 0xFF);
        StringBuilder P = new StringBuilder(32);
        for (int i = 0; i < 32; i += 2) {
            int b = Integer.parseInt(H1.substring(i, i + 2), 16);
            P.append(String.format("%02x", ((b + 1) * k) & 0xFF));
        }
        return md5(P.toString() + H2);
    }
}
```

> ⚠️ 这两个常量**只对当前这版脚本有效**。脚本换版本后需用 §6.1 重新计算，
> 或用 §7.2 的 JS 引擎方案。

### 6.3 性质

| 性质 | 说明 |
|---|---|
| 与请求参数无关 | `source`/`id`/`quality` 不影响 `si`，同一 `ts` 可复用于多个请求 |
| 与随机数无关 | 完全确定性 |
| 依赖 `ts` 的低字节 | 只有 `ts & 0xFF` 参与，256 个值循环 |
| 依赖完整脚本文本 | 一个字节都不能差 |
| 时间窗口 | `ts` 需在 **5 分钟内**（60s 通过，300s 失败） |

### 6.4 验证

用 JS 插件实测运行（`ts=1793695891153`）逐位比对：

```
h1 = 978e0b04db2b0dddc41085b85ae4fb71
h2 = 72e3d795b46dbd5672e17bd57e905eb0
k  = (0xd1 + 0x2D) & 0xFF = 0xFE
P  = d0e2e8f648a8e44476def48e4a36081c
si = 08464dedc6a1f972c641d595e7204c55   ← 与脚本实际发出的 si 一致
```

`k` 的偏移量 `0x2D` 由 5 组不同 `ts` 反解确认（`k - (ts & 0xFF)` 恒为 `0x2D`）：

| ts 末字节 | k | k − low |
|---|---|---|
| `0xd1` | `0xfe` | `0x2d` |
| `0xd2` | `0xff` | `0x2d` |
| `0xd3` | `0x00` | `0x2d` |
| `0xb9` | `0xe6` | `0x2d` |
| `0x31` | `0x5e` | `0x2d` |

用该公式向真实服务端请求，返回 `HTTP 200` + 有效播放地址。

> ⚠️ `h2` 构造是最易错的地方：JS 的 `[...str].join(ZWSP)` 只在
> **字符之间**插入分隔符。若误写成每个字符后都追加，会多出一个尾部零宽字符，
> 导致 `h2` 完全错误。
>
> ⚠️ `k` 的偏移量必须是 `+0x2D`。早期版本误写为 `-0x51`（等价于 `+0x2F`），
> 会稳定返回 `403 脚本完整性验证失败`。

---

## 7. 完整 Java 实现

```java
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class LxSigner {

    // ===== 网络客户端（单例，复用连接池） =====
    public static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build();

    // ===== si 计算所需常量 =====
    private static final String H1_SALT = "Nd7Sk/2Mj9s/Vdk=";
    private static final char ZWSP = '​';

    public static final String BASE_URL    = "https://88.lxmusic.xn--fiqs8s";
    public static final String SIGN_SALT   = "LxSrv@2026#Sig";
    public static final String FINGERPRINT = "42bc92aaf1a30247e40eab9523ca0713";
    public static final String VERSION     = "7";

    private static final String[] S2_MUSIC_URL = {"/L", "vx", "4S", "sr", "/v"};
    private static final String[] S2_CONFIG    = {"/L", "rx", "cS", "or", "nv"};

    private LxSigner() {}

    public static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("MD5 unavailable", e);
        }
    }

    // ===== si =====
    public static String si(String script, long ts) {
        String h1 = md5(script.toLowerCase() + H1_SALT);

        String up = script.toUpperCase();
        StringBuilder sb = new StringBuilder(up.length() * 2);
        for (int i = 0; i < up.length(); i++) {
            if (i > 0) sb.append(ZWSP);
            sb.append(up.charAt(i));
        }
        String h2 = md5(sb.toString());

        int k = (int) (((ts & 0xFF) + 0x2D) & 0xFF);
        StringBuilder pb = new StringBuilder(32);
        for (int i = 0; i < 32; i += 2) {
            int b = Integer.parseInt(h1.substring(i, i + 2), 16);
            pb.append(String.format("%02x", ((b + 1) * k) & 0xFF));
        }

        return md5(pb.toString() + h2);
    }

    // ===== 签名参数 =====
    public static String signE(long ts) {
        return md5(String.valueOf(ts));
    }

    public static String genTo(long ts) {
        String hex = BigInteger.valueOf(ts).toString(16);
        String key = md5(String.valueOf(ts));
        StringBuilder out = new StringBuilder(hex.length() * 2);
        for (int i = 0; i < hex.length(); i++) {
            int nibbleChar = hex.charAt(i);
            int keyByte = Integer.parseInt(key.substring(i * 2, i * 2 + 2), 16);
            out.append(String.format("%02x", (nibbleChar ^ keyByte) & 0xff));
        }
        return out.toString();
    }

    public static String signS2(String path, long ts, boolean isConfig) {
        String[] salts = isConfig ? S2_CONFIG : S2_MUSIC_URL;
        String h = md5(path + "|" + ts + "|" + FINGERPRINT + "|" + SIGN_SALT);
        for (String salt : salts) h = md5(h + salt);
        return h;
    }

    public static String signS3(String source, String id, String quality, long ts) {
        String idRev = new StringBuilder(id).reverse().toString();
        String canonical = source + "|" + idRev + "|" + quality + "|" + VERSION
                         + "|" + FINGERPRINT + "|" + ts + "|" + SIGN_SALT;
        String h = md5(canonical);
        for (int i = 0; i < 3; i++) h = md5(h + SIGN_SALT);
        return h;
    }

    public static String buildMusicUrl(String source, String id, String quality,
                                       long ts, String si) {
        String path = "/v4s/url/" + source + "/" + id + "/" + quality;
        return BASE_URL + path
             + "?e="  + signE(ts)
             + "&to=" + genTo(ts)
             + "&fp=" + FINGERPRINT
             + "&s2=" + signS2(path, ts, false)
             + "&v="  + VERSION
             + "&si=" + si
             + "&s3=" + signS3(source, id, quality, ts);
    }

    public static String messageOf(int code, String msg) {
        switch (code) {
            case 0:  return "success";
            case 1:  return "block ip";
            case 2:  return "get music url failed";
            case 4:  return "internal server error";
            case 5:  return "too many requests";
            case 6:  return "param error";
            default: return msg != null && !msg.isEmpty() ? msg : "unknow error";
        }
    }

    // ===== 极简 JSON 取值 =====
    public static String jsonString(String json, String key) {
        String v = rawValue(json, key);
        if (v == null) return null;
        v = v.trim();
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            v = v.substring(1, v.length() - 1);
        }
        return "null".equals(v) ? null
             : v.replace("\\/", "/").replace("\\\"", "\"").replace("\\\\", "\\");
    }

    public static int jsonInt(String json, String key) {
        String v = rawValue(json, key);
        if (v == null) return Integer.MIN_VALUE;
        try { return Integer.parseInt(v.trim()); }
        catch (NumberFormatException e) { return Integer.MIN_VALUE; }
    }

    private static String rawValue(String json, String key) {
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return null;
        int colon = json.indexOf(':', i + needle.length());
        if (colon < 0) return null;
        int p = colon + 1;
        while (p < json.length() && Character.isWhitespace(json.charAt(p))) p++;
        if (p >= json.length()) return null;
        if (json.charAt(p) == '"') {
            int start = p++;
            while (p < json.length()) {
                char c = json.charAt(p);
                if (c == '\\') { p += 2; continue; }
                if (c == '"') { p++; break; }
                p++;
            }
            return json.substring(start, p);
        }
        int start = p;
        while (p < json.length() && ",}]".indexOf(json.charAt(p)) < 0) p++;
        return json.substring(start, p).trim();
    }

    // ===== 调用示例（OkHttp） =====
    public static void main(String[] args) throws Exception {
        // 脚本原文：从 assets 或文件读取，必须一字不差
        String script = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get("lx-music-source-v7.js")),
                StandardCharsets.UTF_8);

        long ts = System.currentTimeMillis();
        String si = si(script, ts);

        String url = buildMusicUrl("kw", "228908", "flac", ts, si);

        Request req = new Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("User-Agent", "lx-music-mobile/2.0.0")
                .addHeader("Accept", "application/json")
                .get()
                .build();

        try (Response resp = CLIENT.newCall(req).execute()) {
            String json = resp.body() == null ? "" : resp.body().string();
            int code = jsonInt(json, "code");
            if (code == 0) {
                System.out.println("播放地址: " + jsonString(json, "data"));
            } else {
                System.out.println("失败: " + messageOf(code, jsonString(json, "msg")));
            }
        }
    }
}
```

### 7.1 OkHttp 客户端（Android 推荐）

`LxSigner` 只负责算签名，网络层用 OkHttp 即可：

```java
import okhttp3.*;
import java.io.IOException;

public class LxOkHttp {

    /** 同步请求：必须在子线程调用（Android 主线程禁止网络操作）。 */
    public static String fetchMusicUrl(String url) throws IOException {
        Request req = new Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("User-Agent", "lx-music-mobile/2.0.0")
                .addHeader("Accept", "application/json")
                .get()
                .build();

        // try-with-resources 保证 Response 关闭，避免连接泄漏
        try (Response resp = LxSigner.CLIENT.newCall(req).execute()) {
            String json = resp.body() == null ? "" : resp.body().string();

            if (!resp.isSuccessful()) {
                throw new IOException("HTTP " + resp.code() + " " + json);
            }

            int code = LxSigner.jsonInt(json, "code");
            if (code == 0) {
                return LxSigner.jsonString(json, "data");
            }
            throw new RuntimeException(
                    LxSigner.messageOf(code, LxSigner.jsonString(json, "msg")));
        }
    }

    /** 异步请求：可直接在 UI 线程发起，回调在 OkHttp 线程池。 */
    public interface UrlCallback {
        void onSuccess(String musicUrl);
        void onFailure(Exception e);
    }

    public static Call enqueueMusicUrl(String url, UrlCallback cb) {
        Request req = new Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("User-Agent", "lx-music-mobile/2.0.0")
                .addHeader("Accept", "application/json")
                .get()
                .build();

        Call call = LxSigner.CLIENT.newCall(req);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call c, IOException e) {
                cb.onFailure(e);
            }

            @Override
            public void onResponse(Call c, Response resp) {
                try (Response r = resp) {
                    String json = r.body() == null ? "" : r.body().string();
                    if (!r.isSuccessful()) {
                        cb.onFailure(new IOException("HTTP " + r.code() + " " + json));
                        return;
                    }
                    int code = LxSigner.jsonInt(json, "code");
                    if (code == 0) {
                        cb.onSuccess(LxSigner.jsonString(json, "data"));
                    } else {
                        cb.onFailure(new RuntimeException(
                                LxSigner.messageOf(code, LxSigner.jsonString(json, "msg"))));
                    }
                } catch (Exception e) {
                    cb.onFailure(e);
                }
            }
        });
        return call;
    }
}
```

依赖（`app/build.gradle`）：

```gradle
dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
```

> Android 6.0+ 默认禁止明文 HTTP。若返回的播放地址是 `http://`，
> 需在 `AndroidManifest.xml` 的 `<application>` 上加
> `android:usesCleartextTraffic="true"`，或用 `networkSecurityConfig` 精确放行
> `car-er.kuwo.cn` 等域名。

### 7.2 JS 引擎方案（Rhino，脚本更新时用它）

`si` 依赖脚本文本。若脚本换了新版本，不必重新推导算法，直接用 JS 引擎跑原脚本即可。

选 **Rhino** 而不是 QuickJS/J2V8 的理由：

| | Rhino | QuickJS | J2V8 |
|---|---|---|---|
| 实现 | 纯 Java | 原生 .so | 原生 .so |
| 集成 | Maven 一行 | 需 ABI 分包 | 需 ABI 分包 |
| APK 增量 | ~1.4 MB | ~1 MB | ~3 MB+ |
| Android 支持 | 直接可用 | 需加载 so | 需加载 so |

依赖：

```gradle
dependencies {
    implementation("org.mozilla:rhino:1.7.14")
}
```

完整实现（**已实测跑通，返回真实播放地址**）：

```java
import org.mozilla.javascript.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class LxJsEngine {

    private final String rawScript;

    public LxJsEngine(String rawScript) {
        this.rawScript = rawScript;
    }

    static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** 在指定时间戳下执行脚本，取出它产生的 si。 */
    public String computeSi(long ts) {
        Context cx = Context.enter();
        try {
            cx.setOptimizationLevel(-1);        // Android 必须解释执行
            cx.setLanguageVersion(Context.VERSION_ES6);
            Scriptable scope = cx.initStandardObjects();

            installHost(cx, scope);
            scope.put("globalThis", scope, scope);

            // 固定时间 + 拦截 md5 取第 4 次调用的输入
            cx.evaluateString(scope,
                "Date.now = function(){ return " + ts + "; };" +
                "var __calls = 0, __siInput = null;" +
                "var __origMd5 = lx.utils.crypto.md5;" +
                "lx.utils.crypto.md5 = function(s){" +
                "  if (__calls === 3) __siInput = String(s);" +
                "  __calls++;" +
                "  return __origMd5(s);" +
                "};", "hook", 1, null);

            cx.evaluateString(scope, rawScript, "script", 1, null);

            Object siInput = cx.evaluateString(scope, "__siInput", "get", 1, null);
            if (siInput == null || siInput == Undefined.instance) {
                throw new IllegalStateException("脚本未产生 si");
            }
            return md5(Context.toString(siInput));
        } finally {
            Context.exit();
        }
    }

    private void installHost(Context cx, Scriptable scope) {
        Scriptable lx = cx.newObject(scope);
        Scriptable utils = cx.newObject(scope);

        Scriptable crypto = cx.newObject(scope);
        crypto.put("md5", crypto, fn((c, s, t, a) -> md5(Context.toString(a[0]))));
        crypto.put("randomBytes", crypto, fn((c, s, t, a) -> {
            int n = (int) Context.toNumber(a[0]);
            Object[] out = new Object[n];
            for (int i = 0; i < n; i++) out[i] = (int) (Math.random() * 256);
            return c.newArray(s, out);
        }));
        crypto.put("aesEncrypt", crypto, fn((c, s, t, a) -> c.newObject(s)));
        crypto.put("rsaEncrypt", crypto, fn((c, s, t, a) -> c.newObject(s)));

        Scriptable buffer = cx.newObject(scope);
        buffer.put("from", buffer, fn((c, s, t, a) -> a[0]));
        buffer.put("bufToString", buffer, fn((c, s, t, a) -> Context.toString(a[0])));

        utils.put("crypto", utils, crypto);
        utils.put("buffer", utils, buffer);
        utils.put("zlib", utils, cx.newObject(scope));

        Scriptable info = cx.newObject(scope);
        info.put("name", info, "独家音源");
        info.put("description", info, "");
        info.put("version", info, "7");
        info.put("author", info, "w");
        info.put("homepage", info, "");
        info.put("rawScript", info, rawScript);   // 关键：必须是原文

        Scriptable ev = cx.newObject(scope);
        ev.put("inited", ev, "inited");
        ev.put("request", ev, "request");
        ev.put("updateAlert", ev, "updateAlert");

        lx.put("version", lx, "2.0.0");
        lx.put("env", lx, "mobile");
        lx.put("utils", lx, utils);
        lx.put("currentScriptInfo", lx, info);
        lx.put("EVENT_NAMES", lx, ev);
        lx.put("on", lx, fn((c, s, t, a) -> Context.getUndefinedValue()));
        lx.put("send", lx, fn((c, s, t, a) -> Context.getUndefinedValue()));
        lx.put("request", lx, fn((c, s, t, a) -> Context.getUndefinedValue()));

        scope.put("lx", scope, lx);
    }

    private interface Handler {
        Object call(Context c, Scriptable s, Scriptable t, Object[] a) throws Exception;
    }

    private static BaseFunction fn(Handler h) {
        return new BaseFunction() {
            @Override
            public Object call(Context c, Scriptable s, Scriptable t, Object[] a) {
                try { return h.call(c, s, t, a); }
                catch (RuntimeException e) { throw e; }
                catch (Exception e) { throw Context.throwAsScriptRuntimeEx(e); }
            }
        };
    }
}
```

调用：

```java
String script = readFromAssets("lx-music-source-v7.js");   // 58760 字符原文

long ts = System.currentTimeMillis();
String si = new LxJsEngine(script).computeSi(ts);

String url = LxSigner.buildMusicUrl("kw", "228908", "flac", ts, si);
String playUrl = LxOkHttp.fetchMusicUrl(url);
```

**实测结果**（桌面 JVM）：

```
ts = 1793354149084
si = a3db0962303bb904bbcedeae4b397787
耗时 = 742 ms
播放地址: http://car-er.kuwo.cn/85833bf457ef21b498aff044738b0d74/6ae469a6/resource/30106/trackmedia/F000000bYDlc2XxKLs.flac
```

### 7.3 两种方案怎么选

| 场景 | 推荐 |
|---|---|
| 脚本版本固定，追求性能和包体 | **§6 纯 Java 算法** |
| 脚本会更新，不想跟着改代码 | **§7.2 Rhino** |
| 需要完整的源脚本能力（`inited`/`updateAlert`） | §7.2 Rhino |
| androidTest 里做协议验证 | **§6 常量版**（不读文件） |

**代价对比**：

- 纯 Java：零依赖、微秒级；但脚本一改就要重算 `h1`/`h2` 或重新推导 `P`
- Rhino：1.4MB 依赖、约 700ms 启动；但脚本换了直接替换文件即可

实际工程里推荐：**默认用纯 Java，同时在 assets 里保留脚本原文**。
当服务端返回 `脚本完整性验证失败` 时（说明脚本升版了），自动降级到 Rhino 路径重算，或提示更新常量。

---

## 8. 请求与响应

### 8.1 `GET /v4s/url/{source}/{id}/{quality}`

**路径参数**

| 参数 | 取值 | 说明 |
|---|---|---|
| `source` | `kw` `kg` `tx` `wy` `mg` | 音乐源，`local` 会抛 `upsupported local file` |
| `id` | 纯数字字符串 | 如 `228908`。**不含 `MUSIC_` 前缀** |
| `quality` | `128k` `320k` `flac` `flac24bit` | 透传 |

**成功响应**

```json
{
  "code": 0,
  "msg": "success",
  "data": "http://car-er.kuwo.cn/22b04ce814c4044b945fefd0b5f9346f/6ae93f7d/resource/30106/trackmedia/M500000bYDlc2XxKLs.mp3",
  "extra": {
    "cache": false,
    "quality": { "target": "128k", "result": "128k" },
    "expire": { "time": 1793674637, "canExpire": true }
  }
}
```

- `code` 必须**严格等于数字 `0`**（`"0"` 字符串和 `200` 都不认）
- `data` 是字符串，直接作为播放地址
- `extra.expire.time` 为过期时间（Unix 秒）
- `extra.quality.target` / `result` 为请求音质与实际音质

**错误码映射**

| `code` | 文案 |
|---|---|
| `1` | `block ip` |
| `2` | `get music url failed` |
| `4` | `internal server error` |
| `5` | `too many requests` |
| `6` | `param error` |
| 其他（含 `3`） | 取响应体 `msg` |
| 字段缺失 | `unknow error` |

**服务端拒绝时的典型响应**

```json
{"code":1,"msg":"脚本完整性验证失败","data":null}
{"code":1,"msg":"时间签名验证失败","data":null}
```

### 8.2 `GET /rconfig`

签名同 §2-4（盐序列用 `/rconfig` 那组），响应内容**不被使用**，失败也可忽略。

---

## 9. 自测用例

以下用例可直接用来验证 Java 实现（已实测全部通过）：

```java
long ts = 1793326730071L;

// §2
assertEquals("391d23f7b059e185d719135ed7d862a9", LxSigner.signE(ts));

// §3
assertEquals("087c12cfd16080b1b52c24", LxSigner.genTo(ts));

// §4
assertEquals("d6fb6a374c61df86a78824b04d96a1ef",
    LxSigner.signS2("/v4s/url/kw/228908/128k", ts, false));

// §5
assertEquals("9e94e0e2933b5c7e1d027b14ceb8cf21",
    LxSigner.signS3("kw", "228908", "128k", ts));

// §6 si —— 需要脚本原文
String script = readFile("lx-music-source-v7.js");   // 58760 字符
assertEquals("73e041416c6bf0e4d9d42eac5ce8231f", LxSigner.si(script, ts));

// §7 完整 URL
assertEquals(
  "https://88.lxmusic.xn--fiqs8s/v4s/url/kw/228908/128k" +
  "?e=391d23f7b059e185d719135ed7d862a9" +
  "&to=087c12cfd16080b1b52c24" +
  "&fp=42bc92aaf1a30247e40eab9523ca0713" +
  "&s2=d6fb6a374c61df86a78824b04d96a1ef" +
  "&v=7" +
  "&si=73e041416c6bf0e4d9d42eac5ce8231f" +
  "&s3=9e94e0e2933b5c7e1d027b14ceb8cf21",
  LxSigner.buildMusicUrl("kw", "228908", "128k", ts,
      "73e041416c6bf0e4d9d42eac5ce8231f"));
```

### 另一组真实抓包校验（`doc/[3]`）

```java
long ts = 1793671035826L;

assertEquals("263e70803468a7a1a1d72a54c0336a4f", LxSigner.signE(ts));
assertEquals("175f41b95259c1c7c3b518", LxSigner.genTo(ts));
assertEquals("f36354bb5b7c2f85aee3e38494affe0a",
    LxSigner.signS2("/v4s/url/kw/228908/128k", ts, false));
assertEquals("80d706750b4e7f052c10b4e58586f112",
    LxSigner.signS3("kw", "228908", "128k", ts));
```

### 端到端验证结果

**纯 Java 实现，全程不执行脚本**，向真实服务端请求：

```
ts=1793329679080
si=3ddb6a5f6848ca70510738e73ec1f0e1
GET https://88.lxmusic.xn--fiqs8s/v4s/url/kw/228908/flac?e=c013ca40...&to=f172fb78...&s2=bb916b48...&v=7&si=3ddb6a5f...&s3=01155d5d...
HTTP 200
播放地址: http://car-er.kuwo.cn/977a55c3e423d4fe6892da1ea03e02bb/6ae40a10/resource/30106/trackmedia/F000000bYDlc2XxKLs.flac
```

OkHttp 同步 / 异步双路径实测：

```
同步请求 OK: http://car-er.kuwo.cn/8b886f567e1f7cd1a5ef6dc667a62d6f/6ae4117a/resource/30106/trackmedia/F000000bYDlc2XxKLs.flac
异步请求 OK: http://car-er.kuwo.cn/8b886f567e1f7cd1a5ef6dc667a62d6f/6ae4117a/resource/30106/trackmedia/F000000bYDlc2XxKLs.flac
```

---

## 10. 已知陷阱

| 陷阱 | 说明 |
|---|---|
| `to` 用了数值而非字符 | 是 `hex.charAt(i)` 的 ASCII 码参与异或 |
| `s3` 忘记反转 id | 路径用正序，canonical 用反序 |
| `s3` 只做 3 次 md5 | 实际是 1 次 + 3 轮盐 = 4 次 |
| `s2` 的 path 带了查询串 | 只传路径部分 |
| `h2` 尾部多插了零宽字符 | `join` 只在**字符之间**插入，n 个字符只插 n-1 个 |
| `si` 的 `k` 算错 | `k = ((ts & 0xFF) + 0x2D) & 0xFF`，只取最低字节，偏移是 `+0x2D` 不是 `-0x51` |
| `si` 的 `h1` 没先小写 | `h1` 用小写脚本，`h2` 用大写脚本 |
| `ts` 与 `si` 不配套 | 必须用同一个 ts，且需在 5 分钟窗口内 |
| `id` 带了 `MUSIC_` 前缀 | 路径里只用纯数字 |
| 响应里找 `data.url` | `data` 本身就是 URL 字符串 |
| Android 明文 HTTP 被拦 | 播放地址是 `http://`，需配 `usesCleartextTraffic` |
| 没关闭 Response | OkHttp 不关 `Response` 会泄漏连接，必须 try-with-resources |
| androidTest 读本地路径 | 设备上没有 `D:\` 路径，用 §6.2 常量版或打包进 assets |
