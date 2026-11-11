package com.example.taskmanager.service;

/**
 * 站内提醒的外推通道
 *
 * 只推聚合消息（「你有 N 条任务提醒」），不带任务正文：
 * 内容要过第三方，少发细节少泄露。站内通知仍然是完整的。
 */
public interface PushNotifier {

    /**
     * 发一条文本
     *
     * 未启用或没配凭据时静默返回；发送失败抛 RuntimeException，由调用方决定是否吞掉。
     */
    void send(String text);
}
