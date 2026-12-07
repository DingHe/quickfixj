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

import java.util.ArrayList;

/**
 * Common base interface for acceptors and initiators.
 */
// Connector 是服务端连接器（Acceptor）与客户端连接器（Initiator）的公共基础接口。
// 核心职责是统一管理 FIX 网络连接的生命周期和会话状态：
// 生命周期控制：启动连接监听/发起连接（start），以及优雅或强制登出并关闭连接（stop / stop(boolean force)）。
// 连接状态查询：判断当前是否有已建立并完成 FIX 登录（Logon）的活跃会话（isLoggedOn）。
// 会话列表获取：返回当前连接器所管理的所有 FIX 会话标识（getSessions）。
public interface Connector {

    /**
     * Start accepting connections. Returns immediately. See implementations of
     * this interface potential threading issues.
     * This method must not be called by several threads concurrently.
     * 
     * @throws ConfigError Problem with acceptor configuration.
     * @throws RuntimeError Other unspecified error
     */
    // 启动连接器（对 Acceptor 而言是开始监听并接受客户端连接；对 Initiator 而言是开始尝试向对端发起连接并建立会话）
    void start() throws ConfigError, RuntimeError;

    /**
     * Logout existing sessions, close their connections, and stop accepting new
     * connections.
     * This method must not be called by several threads concurrently.
     */
    // 停止连接器——先登出（Logout）现有会话、关闭网络连接，并停止接受或发起新的连接。
    default void stop() {
        stop(false);
    }

    /**
     * Stops all sessions, optionally waiting for logout completion.
     * This method must not be called by several threads concurrently.
     *
     * @param force don't wait for logout before disconnect.
     */
    void stop(boolean force);

    /**
     * Checks the logged on status of the session.
     *
     * @return true is any session is logged on, false otherwise.
     */
    // 检查当前连接器管理的会话是否处于已登录（Logged On）状态。
    boolean isLoggedOn();

    /**
     * Returns the sessions managed by this acceptor.
     *
     * @return the sessions associated with this acceptor
     */
    // 获取当前连接器所管理的所有 FIX 会话标识（SessionID，通常由 BeginString、SenderCompID、TargetCompID 等组成）列表。
    ArrayList<SessionID> getSessions();
}
