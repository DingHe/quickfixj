/*******************************************************************************
 * Copyright (c) quickfixengine.org  All rights reserved.
 *
 * This file is part of the QuickFIX FIX Engine
 *
 * This file may be distributed under the terms of the quickfixengine.org
 * license as defined by quickfixengine.org and appearing in the file
 * LICENSE included in the packaging of this file.
 *
 * This file is provided AS IS with NO WARRANTY OF ANY KIND, INCLUDING
 * THE WARRANTY OF DESIGN, MERCHANTABILITY AND FITNESS FOR A
 * PARTICULAR PURPOSE.
 *
 * See http://www.quickfixengine.org/LICENSE for licensing information.
 *
 * Contact ask@quickfixengine.org if any conditions of this licensing
 * are not clear to you.
 ******************************************************************************/

package quickfix.mina;

import quickfix.Message;
import quickfix.Session;
import quickfix.SessionID;

/**
 * An interface implemented by various FIX event handling strategies. Currently,
 * it only handles message reception events.
 */
// FIX 事件处理策略接口（目前主要负责接收到的 FIX 消息事件分发与队列监控）。
// 核心职责包括：
// 解耦网络接收与消息处理线程模型：将底层网络/I/O 层收到的 FIX 消息（onMessage）交由具体策略执行——例如单线程顺序排队处理、按会话分派线程处理，或结合外部执行器处理，从而控制并发度、线程归属与消息顺序性。
// 定义事件队列控制常量：提供等待新消息的超时时间常量（THREAD_WAIT_FOR_MESSAGE_MS）以及表示连接断开/流结束的哨兵消息对象（END_OF_STREAM）。
// 关联连接器与暴露队列积压指标：提供获取所属 SessionConnector 的方法，以及全局或按 SessionID 维度查询待处理事件队列长度的方法，便于监控与背压/积压排查。
public interface EventHandlingStrategy {
    /**
     * Constant indicating how long we wait for an incoming message. After
     * thread has been asked to stop, it can take up to this long to terminate.
     */
    // 等待新到达消息的轮询/阻塞超时时间常量（单位为毫秒，值为 250）。当处理线程在等待队列消息并收到停止请求时，最多可能需要等待该时长才能唤醒并退出线程。
    long THREAD_WAIT_FOR_MESSAGE_MS = 250;

    // will be put to the eventQueue to signal a disconnection
    // 流结束/连接断开哨兵消息实例（放入事件队列中作为特殊标记），用于通知消费者线程某个会话的连接已断开或输入流已结束。
    Message END_OF_STREAM = new Message();
    // 处理/分发指定 FIX 会话接收到的消息事件。
    void onMessage(Session quickfixSession, Message message);

    /**
     * @return the SessionConnector associated with this strategy
     */
    // 获取与当前事件处理策略关联的 SessionConnector
    SessionConnector getSessionConnector();
    // 获取当前事件处理策略中待处理事件的队列大小
    int getQueueSize();

    int getQueueSize(SessionID sessionID);
}
