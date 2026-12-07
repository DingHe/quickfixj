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
 * Establishes sessions with FIX servers and manages the associated sessions.
 */
// Initiator 是客户端连接器（主动发起连接方）的核心接口，继承自 Connector。
// 主要作用是：
// 主动建立并管理 FIX 会话：作为 FIX 协议中的客户端（Initiator），负责向远端 FIX 服务端（Acceptor）主动发起网络连接、完成 FIX 登录（Logon）并维护关联会话的生命周期。
// 定义 Initiator 专属配置键常量：通过一组 SETTING_* 常量，统一规范了配置文件（如 quickfix.cfg）或 SessionSettings 中仅在连接类型为 "initiator" 时生效的连接参数、本地绑定参数、代理服务器参数以及动态会话开关。

public interface Initiator extends Connector {

    /**
     * Initiator setting for reconnect interval in seconds. Only valid when
     * session connection type is "initiator".
     *
     * @see quickfix.SessionFactory#SETTING_CONNECTION_TYPE
     */
    // 重连间隔配置键（单位通常为秒）。当连接断开或连接失败时，控制 Initiator 隔多久尝试重新连接服务端。仅在连接类型为 "initiator" 时有效。
    String SETTING_RECONNECT_INTERVAL = "ReconnectInterval";

    /**
     * Initiator setting for connection protocol (defaults to "tcp").
     */
    String SETTING_SOCKET_CONNECT_PROTOCOL = "SocketConnectProtocol";

    /**
     * Initiator setting for connection host. Only valid when session connection
     * type is "initiator".
     *
     * @see quickfix.SessionFactory#SETTING_CONNECTION_TYPE
     */
    String SETTING_SOCKET_CONNECT_HOST = "SocketConnectHost";

    /**
     * Initiator setting for connection port. Only valid when session connection
     * type is "initiator".
     *
     * @see quickfix.SessionFactory#SETTING_CONNECTION_TYPE
     */
    String SETTING_SOCKET_CONNECT_PORT = "SocketConnectPort";

    /**
     * Initiator setting for connection timeout. Only valid when session connection
     * type is "initiator".
     *
     * @see quickfix.SessionFactory#SETTING_CONNECTION_TYPE
     */
    String SETTING_SOCKET_CONNECT_TIMEOUT = "SocketConnectTimeout";

    /**
     * Initiator setting for local/bind host. Only valid when session connection
     * type is "initiator".
     *
     * @see quickfix.SessionFactory#SETTING_CONNECTION_TYPE
     */
    String SETTING_SOCKET_LOCAL_HOST = "SocketLocalHost";

    /**
     * Initiator setting for local/bind port. Only valid when session connection
     * type is "initiator".
     *
     * @see quickfix.SessionFactory#SETTING_CONNECTION_TYPE
     */
    String SETTING_SOCKET_LOCAL_PORT = "SocketLocalPort";

    /**
     * Initiator setting for proxy type. Only valid when session connection
     * type is "initiator".
     */
   String SETTING_PROXY_TYPE = "ProxyType";
    
    /**
     * Initiator setting for proxy version. Only valid when session connection
     * type is "initiator".  - http 1.0 / 1.1
     */
    String SETTING_PROXY_VERSION = "ProxyVersion";

    /**
     * Initiator setting for proxy host. Only valid when session connection
     * type is "initiator".
     */
    String SETTING_PROXY_HOST = "ProxyHost";
    
    /**
     * Initiator setting for proxy port. Only valid when session connection
     * type is "initiator".
     */
    String SETTING_PROXY_PORT = "ProxyPort";
    
    /**
     * Initiator setting for proxy port. Only valid when session connection
     * type is "initiator".
     */
    String SETTING_PROXY_USER = "ProxyUser";
    
    /**
     * Initiator setting for proxy port. Only valid when session connection
     * type is "initiator".
     */
    String SETTING_PROXY_PASSWORD = "ProxyPassword";

    /**
     * Initiator setting for proxy domain. Only valid when session connection
     * type is "initiator".
     */
    String SETTING_PROXY_DOMAIN = "ProxyDomain";

    /**
     * Initiator setting for proxy workstation. Only valid when session connection
     * type is "initiator".
     */
    String SETTING_PROXY_WORKSTATION = "ProxyWorkstation";

    /**
     * Leave the corresponding session disconnected until
     * AbstractSocketInitiator.createDynamicSession is called
     */
    String SETTING_DYNAMIC_SESSION = "DynamicSession";

}
