import 'dart:async';

import 'package:flutter/material.dart';
import 'share_sound_engine.dart';

void main() {
  runApp(const ShareSoundApp());
}

class ShareSoundApp extends StatelessWidget {
  const ShareSoundApp({super.key});

  // This widget is the root of your application.
  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'ShareSound',
      theme: ThemeData(
        useMaterial3: true,
        // This is the theme of your application.
        //
        // TRY THIS: Try running your application with "flutter run". You'll see
        // the application has a purple toolbar. Then, without quitting the app,
        // try changing the seedColor in the colorScheme below to Colors.green
        // and then invoke "hot reload" (save your changes or press the "hot
        // reload" button in a Flutter-supported IDE, or press "r" if you used
        // the command line to start the app).
        //
        // Notice that the counter didn't reset back to zero; the application
        // state is not lost during the reload. To reset the state, use hot
        // restart instead.
        //
        // This works for code too, not just values: Most code changes can be
        // tested with just a hot reload.
        colorScheme: ColorScheme.fromSeed(seedColor: Colors.deepPurple),
      ),
      home: const ShareSoundHome(),
    );
  }
}

class ShareSoundHome extends StatefulWidget {
  const ShareSoundHome({super.key});

  @override
  State<ShareSoundHome> createState() => _ShareSoundHomeState();
}

class _ShareSoundHomeState extends State<ShareSoundHome> {
  final ShareSoundEngine _engine = ShareSoundEngine();
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();

  final TextEditingController _roomIdController = TextEditingController(text: 'phong_1');
  final TextEditingController _deviceIdController = TextEditingController(text: '');

  final ScrollController _logScrollController = ScrollController();

  bool _busy = false;
  String _status = 'Sẵn sàng';
  final List<String> _logs = <String>['Sẵn sàng'];

  void _appendLog(String msg) {
    if (!mounted) return;
    final text = msg.trim();

    setState(() {
      _logs.add(text);
      _status = text;

      const maxLogs = 200;
      if (_logs.length > maxLogs) {
        _logs.removeRange(0, _logs.length - maxLogs);
      }
    });

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!_logScrollController.hasClients) return;
      _logScrollController.animateTo(
        _logScrollController.position.maxScrollExtent,
        duration: const Duration(milliseconds: 300),
        curve: Curves.easeOut,
      );
    });
  }

  @override
  void initState() {
    super.initState();
    _engine.events.listen((msg) {
      if (!mounted) return;
      _appendLog(msg);
    });
  }

  @override
  void dispose() {
    _roomIdController.dispose();
    _deviceIdController.dispose();
    _logScrollController.dispose();
    unawaited(_engine.dispose());
    super.dispose();
  }

  Future<void> _startAsSender() async {
    if (_busy) return;
    final formState = _formKey.currentState;
    if (formState == null) return;
    if (!formState.validate()) return;

    final roomId = _roomIdController.text.trim();
    final deviceId = _deviceIdController.text.trim().isEmpty
        ? DateTime.now().millisecondsSinceEpoch.toString()
        : _deviceIdController.text.trim();

    setState(() => _busy = true);
    _appendLog('Đang bắt đầu vai trò Máy A...');

    try {
      await _engine.startSender(
        roomId: roomId,
        deviceId: deviceId,
        sourceAssetName: 'sample.wav',
      );
      _appendLog('Đã gọi startSender.');
    } catch (e, st) {
      // ignore: avoid_print
      print('Lỗi startSender: $e\n$st');
      _appendLog('Lỗi startSender: $e');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _startAsReceiver() async {
    if (_busy) return;
    final formState = _formKey.currentState;
    if (formState == null) return;
    if (!formState.validate()) return;

    final roomId = _roomIdController.text.trim();
    final deviceId = _deviceIdController.text.trim().isEmpty
        ? DateTime.now().millisecondsSinceEpoch.toString()
        : _deviceIdController.text.trim();

    setState(() => _busy = true);
    _appendLog('Đang bắt đầu vai trò Máy B...');

    try {
      await _engine.startReceiver(
        roomId: roomId,
        deviceId: deviceId,
      );
      _appendLog('Đã gọi startReceiver.');
    } catch (e, st) {
      // ignore: avoid_print
      print('Lỗi startReceiver: $e\n$st');
      _appendLog('Lỗi startReceiver: $e');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _stop() async {
    if (_busy) return;

    setState(() => _busy = true);
    _appendLog('Đang dừng...');

    try {
      await _engine.stopAll();
      _appendLog('Đã gọi stopAll.');
    } catch (e, st) {
      // ignore: avoid_print
      print('Lỗi stopAll: $e\n$st');
      _appendLog('Lỗi stopAll: $e');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);

    return Scaffold(
      appBar: AppBar(
        title: const Text('App loa vệ tinh'),
      ),
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: ListView(
            children: [
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Form(
                    key: _formKey,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Text(
                          'Thông tin kết nối',
                          style: theme.textTheme.titleMedium,
                        ),
                        const SizedBox(height: 12),
                        TextFormField(
                          controller: _roomIdController,
                          enabled: !_busy,
                          decoration: const InputDecoration(
                            labelText: 'Mã phòng (roomId)',
                            hintText: 'Ví dụ: phong_1',
                          ),
                          validator: (value) {
                            final v = value?.trim() ?? '';
                            if (v.isEmpty) return 'Vui lòng nhập roomId';
                            if (v.length > 64) return 'roomId quá dài';
                            return null;
                          },
                        ),
                        const SizedBox(height: 12),
                        TextFormField(
                          controller: _deviceIdController,
                          enabled: !_busy,
                          decoration: const InputDecoration(
                            labelText: 'ID thiết bị (deviceId)',
                            hintText: 'Để trống sẽ tự sinh',
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 12),
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text(
                        'Thao tác',
                        style: theme.textTheme.titleMedium,
                      ),
                      const SizedBox(height: 8),
                      Text(
                        'Nguồn trên Máy A: sample.wav từ assets.',
                        style: theme.textTheme.bodyMedium,
                      ),
                      const SizedBox(height: 16),
                      FilledButton(
                        onPressed: _busy ? null : _startAsSender,
                        child: const Text('Máy A (Phát)'),
                      ),
                      const SizedBox(height: 10),
                      FilledButton(
                        onPressed: _busy ? null : _startAsReceiver,
                        child: const Text('Máy B (Nhận)'),
                      ),
                      const SizedBox(height: 10),
                      FilledButton.tonal(
                        onPressed: _busy ? null : _stop,
                        child: const Text('Dừng'),
                      ),
                      const SizedBox(height: 16),
                      Text(
                        'Trạng thái hiện tại: $_status',
                        style: theme.textTheme.labelLarge,
                      ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 12),
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text(
                        'Trạng thái và log',
                        style: theme.textTheme.titleMedium,
                      ),
                      const SizedBox(height: 8),
                      SizedBox(
                        height: 280,
                        child: DecoratedBox(
                          decoration: BoxDecoration(
                            color: theme.colorScheme.surfaceContainerHigh,
                            borderRadius: BorderRadius.circular(12),
                          ),
                          child: Padding(
                            padding: const EdgeInsets.all(12),
                            child: Scrollbar(
                              controller: _logScrollController,
                              thumbVisibility: true,
                              child: ListView.builder(
                                controller: _logScrollController,
                                itemCount: _logs.length,
                                itemBuilder: (context, index) {
                                  final line = _logs[index];
                                  return Padding(
                                    padding: const EdgeInsets.symmetric(vertical: 4),
                                    child: Text(
                                      line,
                                      style: theme.textTheme.bodySmall?.copyWith(height: 1.2),
                                    ),
                                  );
                                },
                              ),
                            ),
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
