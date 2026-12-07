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

import org.apache.mina.core.future.WriteFuture;
import org.apache.mina.core.session.IoSession;
import quickfix.LogUtil;
import quickfix.Responder;
import quickfix.Session;

import java.io.IOException;
import java.net.SocketAddress;

/**
 * The class that partially integrates the QuickFIX/J Session to
 * the MINA networking code.
 */
// quickfix.mina.IoSessionResponder 是 QuickFIX/J 在基于 Apache MINA 网络框架时的 Responder 接口实现类，负责把 quickfix.Session 的会话层操作桥接到底层的 MINA IoSession 连接上。
// 出站报文写入与慢消费者保护：在 send(String data) 中检查 ioSession.getScheduledWriteMessages() 是否达到 maxScheduledWriteRequests 阈值，若对端消费过慢导致积压过多，则主动断开连接（"Slow consumer"）；
// 否则通过 ioSession.write(data) 写出原始 FIX 报文，并可选地按 synchronousWrites 与 synchronousWriteTimeout 等待写入完成（WriteFuture）。
// 连接断开与连接器重置标记：在 disconnect() 中调用 ioSession.closeOnFlush() 在刷完待写数据后优雅关闭 MINA 会话，并设置 SessionConnector.QFJ_RESET_IO_CONNECTOR = Boolean.TRUE 标记。
// 连接地址与关联对象查询：提供对端网络地址字符串获取（getRemoteAddress()），以及包级/私有辅助方法获取底层 IoSession 和绑定在属性中的 Session。
public class IoSessionResponder implements Responder {
    // 底层 Apache MINA 连接会话对象，代表一条具体的 TCP/网络传输通道，用于查询积压写消息数、发起写操作、关闭连接及获取远端地址与属性。
    private final IoSession ioSession;
    // 是否启用同步写等待模式的开关；为 true 时，send(String data) 会阻塞等待 WriteFuture 完成并检查写入结果与超时。
    private final boolean synchronousWrites;
    // 同步写操作的超时等待时长（单位：毫秒），仅在 synchronousWrites 为 true 时生效。
    private final long synchronousWriteTimeout;
    // 允许的已排队待写出消息数量上限（当大于 0 时启用慢消费者保护）；达到或超过该阈值时判定为“慢消费者”并断开连接。
    private final int maxScheduledWriteRequests;

    public IoSessionResponder(IoSession session, boolean synchronousWrites, long synchronousWriteTimeout, int maxScheduledWriteRequests) {
        ioSession = session;
        this.synchronousWrites = synchronousWrites;
        this.synchronousWriteTimeout = synchronousWriteTimeout;
        this.maxScheduledWriteRequests = maxScheduledWriteRequests;
    }

    @Override
    public boolean send(String data) {
        // Check for and disconnect slow consumers.
        if (maxScheduledWriteRequests > 0 && ioSession.getScheduledWriteMessages() >= maxScheduledWriteRequests) {
            try {
                getQFJSession().disconnect("Slow consumer", true);
            } catch (IOException e) {
            }
            return false;
        }

        // The data is written asynchronously in a MINA thread
        // 将原始 FIX 报文字符串发送到 MINA 连接。
        WriteFuture future = ioSession.write(data);
        if (synchronousWrites) {
            try {
                if (!future.awaitUninterruptibly(synchronousWriteTimeout)) {
                    getQFJSession().getLog().onErrorEvent("Synchronous write timed out after " + synchronousWriteTimeout + "ms.");
                    return false;
                }
                if (!future.isWritten()) {
                    return false;
                }
            } catch (RuntimeException e) {
                LogUtil.logThrowable(getQFJSession().getSessionID(), "Synchronous write failed.", e);
                return false;
            }
        }
        return true;
    }
    // 关闭底层 MINA 连接并标记重置 I/O 连接器。
    @Override
    public void disconnect() {
        // We cannot call join() on the CloseFuture returned
        // by the following call. We are using a minimal
        // threading model and calling join will prevent the
        // close event from being processed by this thread (if
        // this thread is the MINA IO processor thread).
        ioSession.closeOnFlush();
        ioSession.setAttribute(SessionConnector.QFJ_RESET_IO_CONNECTOR, Boolean.TRUE);
    }
    // 返回远端连接地址字符串。
    @Override
    public String getRemoteAddress() {
        final SocketAddress remoteAddress = ioSession.getRemoteAddress();
        if (remoteAddress != null) {
            return remoteAddress.toString();
        }
        return null;
    }

    IoSession getIoSession() {
        return ioSession;
    }
    // 从 ioSession 的属性映射中按 SessionConnector.QF_SESSION 键取出并强转为 quickfix.Session 实例（用于 send 中触发慢消费者断开连接以及记录同步写超时/异常日志）
    private Session getQFJSession() {
        return (Session) ioSession.getAttribute(SessionConnector.QF_SESSION);
    }

}
