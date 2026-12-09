// 内置 DeepSeek 引擎 —— 2.5 的第一条真实执行链路。
//
// 只做一件事：把「本机保存的密钥 + Base URL + 模型 + 采样参数」拼成一次
// OpenAI 兼容的 `POST {base}/chat/completions`，`stream: true`，边收边吐文本增量。
//
// 为什么自己解 SSE 而不引 http / dio：
//   · 依赖面越小，构建越稳（本项目是 add-to-app，插件版本被 Flutter 引擎钉死，
//     多一个网络包就多一处要跟着引擎升级的地方）；
//   · 这里只需要一条 POST + 逐行读，`dart:io` 的 HttpClient 已经够用；
//   · **中断必须立刻生效**：用户点「新对话」、切模式、退出页面时，socket 要当场掐断，
//     而不是等下一帧或等某个包的内部取消令牌。
//
// 不在这里做的事（都留在页面层）：
//   · 不存密钥、不读配置 —— 配置由宿主 SharedPreferences 持有，经通道推过来；
//   · 不拼会话历史 —— 历史是页面状态，引擎只认「一次请求要带哪些轮次」；
//   · 不做重试 —— 流式重试会把已经吐出去的字变成两遍，宁可在 UI 上给一个「重发」。

import 'dart:async';
import 'dart:convert';
import 'dart:io';

/// 引擎错误。所有失败（HTTP 非 200、网络不可达、SSE 解析不出内容）都收敛成这一种，
/// 页面只需要 `e.message` 就能给用户一句人话。
class QyraEngineException implements Exception {
  const QyraEngineException(this.message, {this.statusCode});

  /// 面向用户的中文说明（不含堆栈、不含英文异常名）。
  final String message;

  /// HTTP 状态码；本地网络失败时为 null。
  final int? statusCode;

  @override
  String toString() => message;
}

/// 一段对话轮次。[role] 只允许 `system` / `user` / `assistant`。
class QyraChatTurn {
  const QyraChatTurn(this.role, this.content);

  final String role;
  final String content;

  Map<String, String> toJson() => {'role': role, 'content': content};
}

/// 一次请求的全部入参。做成对象而不是 8 个位置参数：
/// 调用点只会漏传参数，不会漏传一个具名对象。
class QyraChatRequest {
  const QyraChatRequest({
    required this.apiKey,
    required this.baseUrl,
    required this.model,
    required this.temperature,
    required this.topP,
    required this.maxTokens,
    required this.turns,
  });

  final String apiKey;
  final String baseUrl;

  /// 真实接口的模型 id（`deepseek-chat` / `deepseek-reasoner`），不是显示名。
  final String model;
  final double temperature;
  final double topP;
  final int maxTokens;
  final List<QyraChatTurn> turns;

  /// 密钥与模型都填了才算"能发"。任一为空时页面显示「未配置」，不发半截请求。
  bool get isReady => apiKey.trim().isNotEmpty && model.trim().isNotEmpty;
}

/// OpenAI 兼容的流式对话客户端。
///
/// 一次实例可以复用（[stream] 串行调用），也可以在页面 dispose 时 [dispose]。
/// **同一时刻只允许一条流**：新的 [stream] 会先 [abort] 掉上一条，
/// 这是「切模式 / 重发」两个场景都需要的语义。
class QyraDeepSeekEngine {
  QyraDeepSeekEngine();

  /// 官方默认 Base URL。用户在面板里清空时回落到它。
  static const String defaultBaseUrl = 'https://api.deepseek.com';

  /// 首字节最多等这么久：DNS + TLS + 排队。
  static const Duration connectTimeout = Duration(seconds: 20);

  /// 两个增量之间最多允许静默这么久（长思考模型首包会慢，给到 90s）。
  static const Duration stallTimeout = Duration(seconds: 90);

  HttpClient? _client;
  HttpClientRequest? _request;
  bool _aborted = false;

  /// 拼端点。允许用户填 `https://api.deepseek.com`、`.../v1`、或整条完整 URL。
  ///
  /// 不做 `/v1` 的自动补全：DeepSeek 与多数兼容端点都同时接受带与不带 `/v1`，
  /// 擅自拼一段反而会让自建网关（`https://host/openai`）404。
  static Uri endpoint(String baseUrl) {
    var base = baseUrl.trim();
    if (base.isEmpty) base = defaultBaseUrl;
    while (base.endsWith('/')) {
      base = base.substring(0, base.length - 1);
    }
    if (base.endsWith('/chat/completions')) return Uri.parse(base);
    return Uri.parse('$base/chat/completions');
  }

  /// 发一次流式请求，逐段吐 `delta.content`。
  ///
  /// 正常结束 = 流自然关闭或收到 `[DONE]`；被 [abort] 打断时流静默结束（不抛错，
  /// 页面已经主动不要了，再抛一个异常只会让 UI 弹一句"请求失败"）。
  Stream<String> stream(QyraChatRequest request) async* {
    if (!request.isReady) {
      throw const QyraEngineException('还没有配置 API Key 或模型，先到「设置 → 连接与密钥」里填好');
    }
    // 新的一条流顶掉旧的：不留两条同时在跑，否则切模式后旧回复还在往气泡里塞字。
    abort();
    _aborted = false;

    final uri = endpoint(request.baseUrl);
    final client = HttpClient()..connectionTimeout = connectTimeout;
    _client = client;

    try {
      final HttpClientRequest httpRequest;
      try {
        httpRequest = await client.postUrl(uri);
      } on SocketException catch (error) {
        throw QyraEngineException('连不上 ${uri.host}，检查网络或 Base URL（${error.osError?.message ?? '连接被拒绝'}）');
      } on HandshakeException {
        throw QyraEngineException('${uri.host} 的证书校验失败，若用的是自建网关请换 https 或改 Base URL');
      }
      _request = httpRequest;

      httpRequest.headers.contentType = ContentType.json;
      httpRequest.headers.set(HttpHeaders.authorizationHeader, 'Bearer ${request.apiKey.trim()}');
      httpRequest.headers.set(HttpHeaders.acceptHeader, 'text/event-stream');
      httpRequest.add(utf8.encode(jsonEncode(_payload(request))));

      final HttpClientResponse response;
      try {
        response = await httpRequest.close();
      } on SocketException catch (error) {
        if (_aborted) return;
        throw QyraEngineException('连接被中断（${error.osError?.message ?? '网络错误'}）');
      }

      if (response.statusCode != HttpStatus.ok) {
        final body = await _readAll(response);
        if (_aborted) return;
        throw QyraEngineException(
          _httpMessage(response.statusCode, body),
          statusCode: response.statusCode,
        );
      }

      var produced = false;
      // `stallTimeout` 是"两段之间"的空档上限，不是整条流的上限：
      // 长回答可以跑几分钟，但连着 90s 一个字都不来，就按超时处理。
      final lines = response
          .transform(utf8.decoder)
          .transform(const LineSplitter())
          .timeout(stallTimeout, onTimeout: (sink) {
        sink.addError(
          QyraEngineException('服务端 ${stallTimeout.inSeconds} 秒内没有新内容，已停止等待'),
        );
        sink.close();
      });

      await for (final line in lines) {
        final text = line.trim();
        if (text.isEmpty) continue;
        if (!text.startsWith('data:')) continue;
        final data = text.substring(5).trim();
        if (data.isEmpty) continue;
        if (data == '[DONE]') break;

        final delta = _deltaOf(data);
        if (delta != null && delta.isNotEmpty) {
          produced = true;
          yield delta;
        }
      }

      if (_aborted) return;
      if (!produced) {
        throw const QyraEngineException('接口返回了空内容，检查模型名是否与 Base URL 匹配');
      }
    } finally {
      // 无论正常结束、抛错还是被打断，socket 都要关：流式连接不关会一直占着
      // HTTP 连接池，几条之后新的请求全部排队（表现为"点了没反应"）。
      _request = null;
      _client = null;
      client.close(force: true);
    }
  }

  /// 掐断当前请求。页面在清空会话、切模式、退出时调用。
  void abort() {
    _aborted = true;
    final request = _request;
    if (request != null) {
      try {
        request.abort();
      } on StateError {
        // 已经关掉了，忽略。
      }
    }
    _request = null;
    _client?.close(force: true);
    _client = null;
  }

  void dispose() => abort();

  Map<String, Object?> _payload(QyraChatRequest request) {
    final payload = <String, Object?>{
      'model': request.model,
      'messages': [for (final turn in request.turns) turn.toJson()],
      'stream': true,
      'temperature': request.temperature,
      'top_p': request.topP,
    };
    // max_tokens <= 0 视为"不限制"，直接不带这个字段：带上 0 会被部分网关当成
    // "最多输出 0 个 token"，返回一条空回复。
    if (request.maxTokens > 0) payload['max_tokens'] = request.maxTokens;
    return payload;
  }

  /// 从一行 `data: {...}` 里取正文增量。
  ///
  /// 只认 `choices[0].delta.content`：
  ///   · R1 的 `reasoning_content` 先丢掉 —— 混进正文会把答案和思考过程搅在一起；
  ///   · 少数网关在流里发整段 `message.content`，这里兜一下，免得空手而归。
  static String? _deltaOf(String data) {
    final Object? decoded;
    try {
      decoded = jsonDecode(data);
    } on FormatException {
      // 心跳、注释行、被截断的半行：跳过，不因为一行脏数据废掉整条流。
      return null;
    }
    if (decoded is! Map) return null;
    final choices = decoded['choices'];
    if (choices is! List || choices.isEmpty) return null;
    final first = choices.first;
    if (first is! Map) return null;
    final delta = first['delta'];
    if (delta is Map) {
      final content = delta['content'];
      if (content is String) return content;
    }
    final message = first['message'];
    if (message is Map) {
      final content = message['content'];
      if (content is String) return content;
    }
    return null;
  }

  static Future<String> _readAll(HttpClientResponse response) async {
    try {
      // 错误响应一般只有几百字节；上限 8KB，防止对端发一个巨大 HTML 把内存吃掉。
      final buffer = StringBuffer();
      await for (final chunk in response.transform(utf8.decoder)) {
        buffer.write(chunk);
        if (buffer.length > 8192) break;
      }
      return buffer.toString();
    } catch (_) {
      return '';
    }
  }

  /// 状态码 → 一句能照着做的话。原始 body 只用来补"谁拒的"。
  static String _httpMessage(int code, String body) {
    final hint = _serverHint(body);
    return switch (code) {
      400 => '请求被拒（400），多半是模型名或参数不被该端点接受$hint',
      401 => '密钥无效或已过期（401），到「设置 → 连接与密钥」里重新填$hint',
      402 => '账户余额不足（402），充值后再试$hint',
      403 => '这个密钥没有该模型的权限（403）$hint',
      404 => '端点不存在（404），检查 Base URL 是否少了或多了路径$hint',
      422 => '参数不合法（422），检查 Temperature / Top-P 的取值$hint',
      429 => '请求太频繁（429），等几秒再发$hint',
      >= 500 => '服务端错误（$code），稍后重试；持续出现说明上游在故障$hint',
      _ => '请求失败（$code）$hint',
    };
  }

  /// 从常见错误体里抠出 `error.message`，追加在中文说明后面。
  static String _serverHint(String body) {
    if (body.trim().isEmpty) return '';
    try {
      final decoded = jsonDecode(body);
      if (decoded is Map) {
        final error = decoded['error'];
        if (error is Map) {
          final message = error['message'];
          if (message is String && message.trim().isNotEmpty) {
            return '：${_clip(message.trim())}';
          }
        }
      }
    } on FormatException {
      // 不是 JSON（网关的 HTML 错误页）：不硬塞进文案。
    }
    return '';
  }

  static String _clip(String text) =>
      text.length <= 80 ? text : '${text.substring(0, 80)}…';
}
