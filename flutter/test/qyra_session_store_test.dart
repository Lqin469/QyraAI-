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
}
