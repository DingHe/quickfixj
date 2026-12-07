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

package quickfix;

/**
 * This is the primary QuickFIX/J interface for processing session messages.
 */
// quickfix.Application 是 QuickFIX/J 引擎中用于处理 FIX 会话生命周期事件以及收发会话级（Administrative）与业务级（Application）消息的核心回调接口。
// 业务系统需要实现该接口，并将实例注入到 SocketInitiator 或 SocketAcceptor 中。
// QuickFIX/J 引擎在底层处理网络连接、序列号管理、心跳与重传的同时，通过 Application 的各个回调方法将关键状态变更和消息流转通知给业务层，使业务代码能够：
// 感知 FIX 会话的创建、登录成功和登出/断开。
// 在发送或接收会话管理消息（如 Logon、Logout、Heartbeat、TestRequest、ResendRequest、SequenceReset）时进行拦截、补充字段或校验登录凭证。
// 在发送业务消息（如 NewOrderSingle、OrderCancelRequest）前修改字段或中止重发过期消息，并在收到对端业务消息（如 ExecutionReport、OrderCancelReject）时执行业务逻辑及协议级异常反馈。
public interface Application {

    /**
     * This method is called when quickfix creates a new session. A session
     * comes into and remains in existence for the life of the application.
     * Sessions exist whether or not a counter party is connected to it. As soon
     * as a session is created, you can begin sending messages to it. If no one
     * is logged on, the messages will be sent at the time a connection is
     * established with the counterparty.
     */
    // 在 QuickFIX/J 创建新的 FIX Session 实例时触发。
    // 该会话一旦创建便伴随应用程序生命周期持续存在，无论当前是否已与交易对手建立网络连接或完成登录。
    // 会话创建后即可向其投递消息；若尚未登录，消息会在与对端建立连接并完成登录后发送。
    void onCreate(SessionID sessionId);

    /**
     * This callback notifies you when a valid logon has been established with a
     * counter party. This is called when a connection has been established and
     * the FIX logon process has completed with both parties exchanging valid
     * logon messages.
     *
     * @param sessionId QuickFIX session ID
     */
    // 在 FIX 会话与交易对手建立连接并完成有效登录交互（双方交换合法的 Logon 消息）后触发。
    // 表示该 sessionId 对应的 FIX 通道已进入可用/已登录状态，适合在此执行登录后初始化任务（如更新界面连接状态、发起订阅或允许发送业务单）。
    void onLogon(SessionID sessionId);

    /**
     * This callback notifies you when an FIX session is no longer online. This
     * could happen during a normal logout exchange or because of a forced
     * termination or a loss of network connection.
     *
     * @param sessionId QuickFIX session ID
     */
    // 在 FIX 会话不再处于在线/已登录状态时触发。
    // 可能由正常的 Logout 握手流程引起，也可能由强制终止、会话超时或网络连接中断导致。适合在此处理断线清理、状态重置或告警通知。
    void onLogout(SessionID sessionId);

    /**
     * This callback provides you with a peek at the administrative messages
     * that are being sent from your FIX engine to the counter party. This is
     * normally not useful for an application however it is provided for any
     * logging you may wish to do. You may add fields in an adminstrative
     * message before it is sent.
     *
     * @param message QuickFIX message
     * @param sessionId QuickFIX session ID
     */
    // 在 QuickFIX/J 引擎向交易对手发送会话管理类消息（Administrative Message）之前回调，供应用层查看或补充字段。
    // 通常用于管理消息日志记录，或在发送前向管理消息（如 Logon）附加自定义字段（例如用户名、密码、重置序列号标记等）。
    void toAdmin(Message message, SessionID sessionId);

    /**
     * This callback notifies you when an administrative message is sent from a
     * counterparty to your FIX engine. This can be useful for doing extra
     * validation on logon messages such as for checking passwords. Throwing a
     * RejectLogon exception will disconnect the counterparty.
     *
     * @param message QuickFIX message
     * @param sessionId QuickFIX session ID
     * @throws FieldNotFound
     * @throws IncorrectDataFormat
     * @throws IncorrectTagValue
     * @throws RejectLogon causes a logon reject
     */
    // 在 QuickFIX/J 引擎收到交易对手发来的会话管理类消息（Administrative Message）时回调，用于处理或校验管理消息。
    void fromAdmin(Message message, SessionID sessionId) throws FieldNotFound, IncorrectDataFormat,
            IncorrectTagValue, RejectLogon;

    /**
     * This is a callback for application messages that you are sending to a
     * counterparty. If you throw a DoNotSend exception in this function, the
     * application will not send the message. This is mostly useful if the
     * application has been asked to resend a message such as an order that is
     * no longer relevant for the current market. Messages that are being resent
     * are marked with the PossDupFlag in the header set to true; If a DoNotSend
     * exception is thrown and the flag is set to true, a sequence reset will be
     * sent in place of the message. If it is set to false, the message will
     * simply not be sent. You may add fields before an application message
     * before it is sent out.
     *
     * @param message QuickFIX message
     * @param sessionId QuickFIX session ID
     * @throws DoNotSend This exception aborts message transmission
     */
    // 在应用程序准备向交易对手发送业务级消息（Application Message）时回调，允许在发出前修改消息或中止发送。
    // 可在消息发出前为其补充字段。
    void toApp(Message message, SessionID sessionId) throws DoNotSend;

    /**
     * This callback receives messages for the application. This is one of the
     * core entry points for your FIX application. Every application level
     * request will come through here. If, for example, your application is a
     * sell-side OMS, this is where you will get your new order requests. If you
     * were a buy side, you would get your execution reports here. If a
     * FieldNotFound exception is thrown, the counterparty will receive a reject
     * indicating a conditionally required field is missing. The Message class
     * will throw this exception when trying to retrieve a missing field, so you
     * will rarely need the throw this explicitly. You can also throw an
     * UnsupportedMessageType exception. This will result in the counterparty
     * getting a business reject informing them your application cannot process
     * those types of messages. An IncorrectTagValue can also be thrown if a
     * field contains a value that is out of range or you do not support.
     *
     * @param message QuickFIX message
     * @param sessionId QuickFIX session ID
     * @throws FieldNotFound
     * @throws IncorrectDataFormat
     * @throws IncorrectTagValue
     * @throws UnsupportedMessageType
     */
    // 接收交易对手发来的业务级消息（Application Message），是 FIX 业务处理的核心入口之一。
    // 所有应用层业务消息都会经过此方法（例如卖方 OMS 在此接收新订单请求，买方 OMS 在此接收成交回报 ExecutionReport）。
    void fromApp(Message message, SessionID sessionId) throws FieldNotFound, IncorrectDataFormat,
            IncorrectTagValue, UnsupportedMessageType;
}
