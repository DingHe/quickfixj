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
 * Used by a Session to send raw FIX message data and to disconnect a
 * connection. This interface is used by Acceptor or Initiator implementations.
 *
 * @see quickfix.Session
 * @see quickfix.Acceptor
 * @see quickfix.Initiator
 */
// quickfix.Responder 是 QuickFIX/J 中隔离 Session 会话逻辑与底层网络传输实现（Acceptor / Initiator）的关键接口。
// 解耦会话状态机与传输层：正如你在 Session.send(String messageString) 中看到的，Session 在完成消息头初始化、序列号加锁/赋值、toAdmin/toApp 回调、消息存储持久化以及 Log.onOutgoing 日志记录后，不会直接操作 Socket 或 MINA IoSession，而是通过 Responder 将原始 FIX 报文写出到网络。
// 连接生命周期与地址查询抽象：除了出站报文写出外，Responder 还向 Session 暴露主动断开底层连接的动作（如协议异常、登出超时或序列号错误触发断开时）以及查询对端网络地址的能力，从而让同一个 Session 可以在不同连接器实现或多次重连之间复用。
public interface Responder {

    /**
     * Send a raw FIX message
     *
     * @param data the raw FIX message data
     * @return true is successful, false if send operation failed
     */
    // 将已序列化的原始 FIX 协议消息字符串发送到对端连接。
    boolean send(String data);

    /**
     * Disconnect the underlying connection.
     */
    // 断开当前会话关联的底层网络连接
    void disconnect();

    /**
     * Provides remote address of the session connection, if any.
     *
     * @return remote address (host:port) if connected, null if not.
     */
    // 获取当前会话底层连接的对端网络地址信息。
    String getRemoteAddress();
}
