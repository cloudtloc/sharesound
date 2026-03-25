import 'dart:async';
import 'package:flutter/services.dart';

class ShareSoundEngine {
  static const MethodChannel _methodChannel = MethodChannel('sharesound/native');
  static const EventChannel _eventChannel = EventChannel('sharesound/events');

  final StreamController<String> _eventController = StreamController<String>.broadcast();
  StreamSubscription<dynamic>? _eventsSubscription;

  Stream<String> get events => _eventController.stream;

  ShareSoundEngine() {
    _eventsSubscription = _eventChannel.receiveBroadcastStream().listen(
      (dynamic event) {
        if (event == null) return;
        _eventController.add(event.toString());
      },
      onError: (Object error, StackTrace st) {
        // In lỗi: log ra console để tiện theo dõi và fix lỗi.
        // ignore: avoid_print
        print('Lỗi EventChannel: $error\n$st');
        _eventController.add('Lỗi EventChannel: $error');
      },
    );
  }

  Future<void> startSender({
    required String roomId,
    required String deviceId,
    required String sourceAssetName,
  }) async {
    try {
      // ignore: avoid_print
      print('Gọi startSender roomId=$roomId deviceId=$deviceId source=$sourceAssetName');
      await _methodChannel.invokeMethod('startSender', {
        'roomId': roomId,
        'deviceId': deviceId,
        'sourceAssetName': sourceAssetName,
      });
    } catch (e, st) {
      // ignore: avoid_print
      print('Lỗi startSender: $e\n$st');
      _eventController.add('Lỗi startSender: $e');
      rethrow;
    }
  }

  Future<void> startReceiver({
    required String roomId,
    required String deviceId,
  }) async {
    try {
      // ignore: avoid_print
      print('Gọi startReceiver roomId=$roomId deviceId=$deviceId');
      await _methodChannel.invokeMethod('startReceiver', {
        'roomId': roomId,
        'deviceId': deviceId,
      });
    } catch (e, st) {
      // ignore: avoid_print
      print('Lỗi startReceiver: $e\n$st');
      _eventController.add('Lỗi startReceiver: $e');
      rethrow;
    }
  }

  Future<void> stopAll() async {
    try {
      // ignore: avoid_print
      print('Gọi stopAll');
      await _methodChannel.invokeMethod('stopAll');
    } catch (e, st) {
      // ignore: avoid_print
      print('Lỗi stopAll: $e\n$st');
      _eventController.add('Lỗi stopAll: $e');
      rethrow;
    }
  }

  Future<void> dispose() async {
    await _eventsSubscription?.cancel();
    await _eventController.close();
  }
}

