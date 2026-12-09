// 会话存储的单元测试（qyra_session_store）。
//
// 这一层的价值全在「宽容」二字：启动路径上任何一次解析失败都不许把 App 拦住。
// 所以下面大部分用例断言的不是「能解析」，而是「解析不了时会退化成什么」。
//
// SharedPreferences 走 `setMockInitialValues`，不碰平台通道 —— store 本身保持静态
// API，不为可测性开注入口。

import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:dsh_app/qyra/shell/qyra_session_store.dart';

QyraStoredMessage _user(String text) => QyraStoredMessage(fromUser: true, text: text);

QyraStoredMessage _bot(String text) =>
    QyraStoredMessage(fromUser: false, text: text, modeId: 'deepseek');

void main() {
  // 没有它，SharedPreferences 的 mock 拿不到 binding。
  TestWidgetsFlutterBinding.ensureInitialized();

  setUp(() {
    SharedPreferences.setMockInitialValues(<String, Object>{});
  });

  test('titleFor 取首条用户消息，压掉换行与连续空格并 trim', () {
    final title = QyraSessionStore.titleFor([
      // 首条是助手消息（冷启动恢复时不该拿它当标题）
      _bot('你好，我在。'),
      _user('  帮我看下\n\n这个   报错  '),
      _user('后面这句不参与取标题'),
    ]);
    expect(title, '帮我看下 这个 报错');
  });

  test('titleFor 超过 20 个 rune 截断补省略号（不是按 UTF-16 长度截）', () {
    // 25 个汉字：按 rune 截 20 个 + 「…」= 21 个字符。
    const text = '一二三四五六七八九十一二三四五六七八九十多出来五个';
    expect(text.runes.length, 25);

    final title = QyraSessionStore.titleFor([_user(text)]);
    expect(title.runes.length, 21);
    expect(title.endsWith('…'), isTrue);
    expect(title, startsWith('一二三四五六七八九十一二三四五六七八九十'));
  });

  test('没有用户消息时标题是「新对话」', () {
    expect(QyraSessionStore.titleFor(const []), '新对话');
    expect(
      QyraSessionStore.titleFor([_bot('只有助手说话'), _user('   ')]),
      '新对话',
    );
  });

  test('encode → decode 往返：id / title / updatedAt / 消息与 activeId 全部保真', () {
    final bundle = QyraSessionBundle(
      activeId: 'b',
      items: [
        QyraSessionEntry(
          id: 'a',
          title: '旧的',
          updatedAt: 1000,
          modeId: 'deepseek',
          messages: [_user('第一句'), _bot('回一句'), _user('第二句')],
        ),
        QyraSessionEntry(
          id: 'b',
          title: '新的',
          updatedAt: 2000,
          modeId: 'aiqyll',
          messages: [
            const QyraStoredMessage(fromUser: true, text: '跑个构建', modeId: 'aiqyll'),
          ],
        ),
      ],
    );

    final restored = QyraSessionStore.decode(QyraSessionStore.encode(bundle));

    expect(restored.activeId, 'b');
    expect(restored.items.map((e) => e.id).toList(), ['a', 'b']);
    expect(restored.items.first.title, '旧的');
    expect(restored.items.first.updatedAt, 1000);
    expect(restored.items.first.modeId, 'deepseek');
    // 条数与顺序都要保真：顺序一乱，对话的因果就反了。
    expect(restored.items.first.messages.length, 3);
    expect(restored.items.first.messages.map((m) => m.text).toList(),
        ['第一句', '回一句', '第二句']);
    expect(restored.items.first.messages.map((m) => m.fromUser).toList(),
        [true, false, true]);
    expect(restored.items.first.messages[1].modeId, 'deepseek');
    expect(restored.items.last.modeId, 'aiqyll');
  });

  test('decode(null) 与坏 JSON 都降级成空 bundle，不抛', () {
    for (final raw in [null, '', '{不是 json', '[]', '{}', '{"items": "x"}']) {
      final bundle = QyraSessionStore.decode(raw);
      expect(bundle.items, isEmpty, reason: 'raw=$raw');
      expect(bundle.activeId, '', reason: 'raw=$raw');
    }
  });

  test('decode 丢掉缺 id 的条目，activeId 不在列表时回落到第一条', () {
    const raw = '{"activeId":"gone","items":[' 
        '{"title":"没有 id 的条目","messages":[]},'
        '{"id":"s1","title":"第一条","updatedAt":10,"messages":[{"fromUser":true,"text":"hi"}]},'
        '{"id":"s2","title":"第二条","updatedAt":11,"messages":[]}'
        ']}';

    final bundle = QyraSessionStore.decode(raw);
    expect(bundle.items.map((e) => e.id).toList(), ['s1', 's2']);
    expect(bundle.activeId, 's1');
    expect(bundle.items.first.messages.single.text, 'hi');
    // 缺 title 时按首条用户消息补，而不是留一串空串进抽屉。
    final noTitle = QyraSessionStore.decode(
      '{"items":[{"id":"s3","messages":[{"fromUser":true,"text":"顶一个标题"}]}]}',
    );
    expect(noTitle.items.single.title, '顶一个标题');
    expect(noTitle.activeId, 's3');
  });

  test('save → load 往返一致（真走 mock prefs）', () async {
    final bundle = QyraSessionBundle(
      activeId: 'x',
      items: [
        QyraSessionEntry(
          id: 'x',
          title: '存一份',
          updatedAt: 1723456789000,
          modeId: 'deepseek',
          messages: [_user('第一句'), _bot('回复')],
        ),
      ],
    );

    await QyraSessionStore.save(bundle);
    final loaded = await QyraSessionStore.load();

    expect(loaded.activeId, 'x');
    expect(loaded.items.single.id, 'x');
    expect(loaded.items.single.title, '存一份');
    expect(loaded.items.single.updatedAt, 1723456789000);
    expect(loaded.items.single.messages.map((m) => m.text).toList(), ['第一句', '回复']);
  });

  // ── 2.8：重命名 / 置顶 / 正文摘要 ────────────────────────────────────────
  //
  // 这三项都是"用户改的"和"自动算的"混在一起，最容易出的 bug 是
  // 「改完下一次落盘又变回去」。所以既要测字段本身，也要测它们能过一遍落盘。

  test('displayTitle：重命名过就用自定义名，没重命名用自动标题', () {
    final plain = QyraSessionEntry(
      id: 'a',
      title: '自动标题',
      updatedAt: 1,
      messages: const [],
    );
    expect(plain.displayTitle, '自动标题');

    final renamed = plain.copyWith(customTitle: '  我起的名字  ');
    // trim 过再比：存的可能是带空白的串，界面上不该出现前后空格。
    expect(renamed.displayTitle, '我起的名字');
    // 自动标题不能被覆盖：它还要留着给"改回自动"用。
    expect(renamed.title, '自动标题');
  });

  test('displayTitle：空白自定义名视为没重命名', () {
    final entry = QyraSessionEntry(
      id: 'a',
      title: '自动标题',
      updatedAt: 1,
      messages: const [],
      customTitle: '   ',
    );
    expect(entry.displayTitle, '自动标题');
  });

  test('copyWith 能用 clearCustomTitle 回到自动标题', () {
    final entry = QyraSessionEntry(
      id: 'a',
      title: '自动标题',
      updatedAt: 1,
      messages: const [],
    )
        .copyWith(customTitle: '手动')
        .copyWith(clearCustomTitle: true);
    expect(entry.customTitle, isNull);
    expect(entry.displayTitle, '自动标题');
  });

  test('excerpt 取最后一条用户消息，压空白并截到 80 个 rune', () {
    final entry = QyraSessionEntry(
      id: 'a',
      title: 't',
      updatedAt: 1,
      messages: [
        _user('很早之前的问题'),
        _bot('很长的回复'),
        _user('  最新  那个\n问题  '),
      ],
    );
    // 助手回复不参与：它往往以代码块结尾，拿它当摘要等于一行 ```
    expect(entry.excerpt, '最新 那个 问题');

    final long = '字' * 100;
    final clipped = QyraSessionEntry(
      id: 'b',
      title: 't',
      updatedAt: 1,
      messages: [_user(long)],
    ).excerpt;
    expect(clipped.runes.length, 81); // 80 + 「…」
    expect(clipped.endsWith('…'), isTrue);
  });

  test('excerpt 没有用户消息时是空串', () {
    final entry = QyraSessionEntry(
      id: 'a',
      title: 't',
      updatedAt: 1,
      messages: [_bot('只有我在说')],
    );
    expect(entry.excerpt, '');
  });

  test('pinned 与 customTitle 能过一遍落盘', () async {
    final bundle = QyraSessionBundle(
      activeId: 'p',
      items: [
        QyraSessionEntry(
          id: 'p',
          title: '自动名',
          updatedAt: 5,
          messages: [_user('钉住我')],
          pinned: true,
          customTitle: '重要',
        ),
      ],
    );
    await QyraSessionStore.save(bundle);
    final loaded = await QyraSessionStore.load();
    expect(loaded.items.single.pinned, isTrue);
    expect(loaded.items.single.customTitle, '重要');
    expect(loaded.items.single.displayTitle, '重要');
  });

  test('老数据缺 pinned / customTitle 时按"没置顶、没重命名"读，不丢条目', () {
    const raw = '{"activeId":"s1","items":['
        '{"id":"s1","title":"老会话","updatedAt":10,"messages":[{"fromUser":true,"text":"hi"}]}'
        ']}';
    final bundle = QyraSessionStore.decode(raw);
    expect(bundle.items.single.pinned, isFalse);
    expect(bundle.items.single.customTitle, isNull);
    expect(bundle.items.single.displayTitle, '老会话');
  });
}
