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

package quickfix.mina.initiator;

import org.apache.mina.core.buffer.IoBuffer;
import org.apache.mina.core.buffer.SimpleBufferAllocator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import quickfix.Application;
import quickfix.ConfigError;
import quickfix.DefaultSessionFactory;
import quickfix.FieldConvertError;
import quickfix.Initiator;
import quickfix.LogFactory;
import quickfix.LogUtil;
import quickfix.MessageFactory;
import quickfix.MessageStoreFactory;
import quickfix.Session;
import quickfix.SessionFactory;
import quickfix.SessionID;
import quickfix.SessionSettings;
import quickfix.field.converter.BooleanConverter;
import quickfix.mina.EventHandlingStrategy;
import quickfix.mina.HostResolutionStrategy;
import quickfix.mina.NetworkingOptions;
import quickfix.mina.ProtocolFactory;
import quickfix.mina.SessionConnector;
import quickfix.mina.ssl.SSLConfig;
import quickfix.mina.ssl.SSLContextFactory;
import quickfix.mina.ssl.SSLContextProvider;
import quickfix.mina.ssl.SSLSupport;

import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Abstract base class for socket initiators.
 */
// 基于 Apache MINA 的Socket 客户端连接器抽象基类，同时继承自 SessionConnector 并实现 Initiator 接口。
// 会话与连接发起器（IoSessionInitiator）的装配：遍历 SessionSettings，筛选出连接类型为 "initiator" 且非动态预留（DynamicSession 不为 true）的会话并实例化 Session，随后为每个会话解析目标地址、重连策略、本地绑定地址、SSL 与代理配置，构建对应的 IoSessionInitiator。
// 动态会话运行时创建：提供 createDynamicSession(SessionID)，支持在连接器运行期间按需动态实例化 Session、注册到父类并创建、启动对应的 IoSessionInitiator
// 多地址与重连调度支持：支持配置多组连接地址（如 SocketConnectHost / SocketConnectPort 后跟 1、2 等索引后缀）及多段重连间隔（ReconnectInterval），并可配置独立重连线程池（scheduledReconnectExecutor）。
//
public abstract class AbstractSocketInitiator extends SessionConnector implements Initiator {

    protected final Logger log = LoggerFactory.getLogger(getClass());
    // 线程安全的集合，保存当前已创建并纳入管理的底层 IoSessionInitiator 实例。
    private final Set<IoSessionInitiator> initiators = ConcurrentHashMap.newKeySet();
    // 专用于重连调度的定时线程池
    private final ScheduledExecutorService scheduledReconnectExecutor;
    // SSL 上下文提供器（默认使用 SSLContextFactory::getInstance），在启用 SSL 时为 IoSessionInitiator 提供 SSLContext 构建能力，构造时通过 Objects.requireNonNull 校验非空。
    private final SSLContextProvider sslContextProvider;
    public static final String QFJ_RECONNECT_THREAD_PREFIX = "QFJ Reconnect Thread-";

    protected AbstractSocketInitiator(Application application,
                                      MessageStoreFactory messageStoreFactory, SessionSettings settings,
                                      LogFactory logFactory, MessageFactory messageFactory) throws ConfigError {
        this(settings, new DefaultSessionFactory(application, messageStoreFactory, logFactory,
                messageFactory));
    }

    protected AbstractSocketInitiator(SessionSettings settings, SessionFactory sessionFactory)
            throws ConfigError {
        this(settings, sessionFactory, 0);
    }

    protected AbstractSocketInitiator(Application application,
                                      MessageStoreFactory messageStoreFactory, SessionSettings settings,
                                      LogFactory logFactory, MessageFactory messageFactory, int numReconnectThreads) throws ConfigError {
        this(application, messageStoreFactory, settings, logFactory, messageFactory, numReconnectThreads,
                SSLContextFactory::getInstance);
    }

    protected AbstractSocketInitiator(Application application,
                                      MessageStoreFactory messageStoreFactory, SessionSettings settings,
                                      LogFactory logFactory, MessageFactory messageFactory, int numReconnectThreads,
                                      SSLContextProvider sslContextProvider) throws ConfigError {
        this(settings, new DefaultSessionFactory(application, messageStoreFactory, logFactory,
                messageFactory), numReconnectThreads, sslContextProvider);
    }

    protected AbstractSocketInitiator(SessionSettings settings, SessionFactory sessionFactory, int numReconnectThreads)
            throws ConfigError {
        this(settings, sessionFactory, numReconnectThreads, SSLContextFactory::getInstance);
    }
    // 主构造方法
    protected AbstractSocketInitiator(SessionSettings settings, SessionFactory sessionFactory, int numReconnectThreads,
                                      SSLContextProvider sslContextProvider) throws ConfigError {
        // 调用 super(settings, sessionFactory)，校验并赋值 sslContextProvider；
        super(settings, sessionFactory);
        this.sslContextProvider = Objects.requireNonNull(sslContextProvider, "sslContextProvider");
        // 配置 MINA 缓冲分配器为 SimpleBufferAllocator 且禁用直接缓冲区（IoBuffer.setUseDirectBuffer(false)）
        IoBuffer.setAllocator(new SimpleBufferAllocator());
        IoBuffer.setUseDirectBuffer(false);
        // 创建指定大小的定时线程池并设置 maximumPoolSize
        if (numReconnectThreads > 0) {
            scheduledReconnectExecutor = Executors.newScheduledThreadPool(numReconnectThreads, new QFScheduledReconnectThreadFactory());
            ((ThreadPoolExecutor) scheduledReconnectExecutor).setMaximumPoolSize(numReconnectThreads);
        } else {
            scheduledReconnectExecutor = null;
        }
    }
    // 初始化阶段的核心编排方法
    protected void createSessionInitiators()
            throws ConfigError {
        try {
            boolean continueInitOnError = isContinueInitOnError();
            // 创建静态会话
            createSessions(continueInitOnError);
            for (final Session session : getSessionMap().values()) {
                // 为每个会话调用 createInitiator(session, continueInitOnError)
                createInitiator(session, continueInitOnError);
            }
        } catch (final FieldConvertError e) {
            throw new ConfigError(e);
        }
    }
    // 方法负责为单个已创建的 Session 解析全部网络传输、重连策略、SSL 加密以及代理服务器配置，实例化底层 MINA 连接发起器 IoSessionInitiator，并将其加入当前连接器的 initiators 集合中。

    private void createInitiator(final Session session, final boolean continueInitOnError) throws ConfigError, FieldConvertError {

        SessionSettings settings = getSettings();
        final SessionID sessionID = session.getSessionID();
        // 读取并解析 ReconnectInterval 配置项（单位为秒），得到重连间隔数组（未配置时默认 [30]）。
        final int[] reconnectingIntervals = getReconnectIntervalInSeconds(sessionID);
        // 解析该会话配置的所有目标连接地址
        final SocketAddress[] socketAddresses = getSocketAddresses(sessionID);
        if (socketAddresses.length == 0) {
            throw new ConfigError("Must specify at least one socket address");
        }

        // 1 minute by default, matches MINA
        // 连接超时、本地绑定地址与网络选项
        int connectTimeout = getSettings().getIntOrDefault(sessionID, Initiator.SETTING_SOCKET_CONNECT_TIMEOUT, 60);

        SocketAddress localAddress = getLocalAddress(settings, session);
        final NetworkingOptions networkingOptions = new NetworkingOptions(getSettings()
                .getSessionProperties(sessionID, true));
        // 初始化 SSL 开关变量 sslEnabled（默认 false）和 SSL 配置对象 sslConfig（默认 null）。
        boolean sslEnabled = false;
        SSLConfig sslConfig = null;
        if (getSettings().isSetting(sessionID, SSLSupport.SETTING_USE_SSL)
                && BooleanConverter.convert(getSettings().getString(sessionID, SSLSupport.SETTING_USE_SSL))) {
            sslEnabled = true;
            sslConfig = SSLSupport.getSslConfig(getSettings(), sessionID);
        }

        // Defaults to true for backwards compatibility
        HostResolutionStrategy hostResolutionStrategy = HostResolutionStrategy.fromReverseDnsEnabled(
                getSettings().getBoolOrDefault(sessionID, SSLSupport.SETTING_REVERSE_DNS_ENABLED, true));
        // 代理服务器参数初始化与读取
        String proxyUser = null;
        String proxyPassword = null;
        String proxyHost = null;

        String proxyType = null;
        String proxyVersion = null;

        String proxyWorkstation = null;
        String proxyDomain = null;

        int proxyPort = -1;

        if (getSettings().isSetting(sessionID, Initiator.SETTING_PROXY_TYPE)) {
            proxyType = settings.getString(sessionID, Initiator.SETTING_PROXY_TYPE);
            if (getSettings().isSetting(sessionID, Initiator.SETTING_PROXY_VERSION)) {
                proxyVersion = settings.getString(sessionID,
                                                  Initiator.SETTING_PROXY_VERSION);
            }

            if (getSettings().isSetting(sessionID, Initiator.SETTING_PROXY_USER)) {
                proxyUser = settings.getString(sessionID, Initiator.SETTING_PROXY_USER);
                proxyPassword = settings.getString(sessionID,
                                                   Initiator.SETTING_PROXY_PASSWORD);
            }
            if (getSettings().isSetting(sessionID, Initiator.SETTING_PROXY_WORKSTATION)
                    && getSettings().isSetting(sessionID, Initiator.SETTING_PROXY_DOMAIN)) {
                proxyWorkstation = settings.getString(sessionID,
                                                      Initiator.SETTING_PROXY_WORKSTATION);
                proxyDomain = settings.getString(sessionID, Initiator.SETTING_PROXY_DOMAIN);
            }

            proxyHost = settings.getString(sessionID, Initiator.SETTING_PROXY_HOST);
            proxyPort = (int) settings.getLong(sessionID, Initiator.SETTING_PROXY_PORT);
        }
        // 实例化 IoSessionInitiator 并注册
        ScheduledExecutorService scheduledExecutorService = (scheduledReconnectExecutor != null ? scheduledReconnectExecutor : getScheduledExecutorService());
        try {
            final IoSessionInitiator ioSessionInitiator = new IoSessionInitiator(session,
                    socketAddresses, localAddress, hostResolutionStrategy, connectTimeout, reconnectingIntervals,
                    scheduledExecutorService, settings, networkingOptions,
                    getEventHandlingStrategy(), getIoFilterChainBuilder(), sslEnabled, sslConfig, sslContextProvider,
                    proxyType, proxyVersion, proxyHost, proxyPort, proxyUser, proxyPassword, proxyDomain, proxyWorkstation);

            initiators.add(ioSessionInitiator);
        } catch (ConfigError e) {
            if (continueInitOnError) {
                LogUtil.logWarning(sessionID, "error during session initialization, continuing... ", e);
            } else {
                throw e;
            }
        }
    }

    // QFJ-482
    private SocketAddress getLocalAddress(SessionSettings settings, final Session session)
            throws ConfigError, FieldConvertError {
        // Check if use of socket local/bind address
        SocketAddress localAddress = null;
        SessionID sessionID = session.getSessionID();
        if (settings.isSetting(sessionID, Initiator.SETTING_SOCKET_LOCAL_HOST)) {
            String host = settings.getString(sessionID, Initiator.SETTING_SOCKET_LOCAL_HOST);
            if ("localhost".equals(host)) {
                throw new ConfigError(Initiator.SETTING_SOCKET_LOCAL_HOST + " cannot be \"localhost\"!");
            }
            int port = 0;
            if (settings.isSetting(sessionID, Initiator.SETTING_SOCKET_LOCAL_PORT)) {
                port = (int) settings.getLong(sessionID, Initiator.SETTING_SOCKET_LOCAL_PORT);
            }
            localAddress = ProtocolFactory.createSocketAddress(ProtocolFactory.SOCKET, host, port);
            session.getLog().onEvent("Using initiator local host: " + localAddress);
        }
        return localAddress;
    }
    // 负责在初始化阶段扫描配置文件，批量创建所有静态（非动态）的客户端（initiator）FIX 会话，并将它们注册到父类的会话管理表中。
    // boolean continueInitOnError（参数）：初始化遇错是否继续的容错开关（源自配置项 ContinueInitOnError，默认 false）。
    private void createSessions(boolean continueInitOnError) throws ConfigError, FieldConvertError {
        // 获取当前连接的全局 SessionSettings 配置对象
        final SessionSettings settings = getSettings();
        final Map<SessionID, Session> initiatorSessions = new HashMap<>();
        // 通过 settings.sectionIterator() 获取配置文件中所有 [SESSION] 区块对应的 SessionID 迭代器，开始逐个遍历配置的所有会话。
        for (final Iterator<SessionID> i = settings.sectionIterator(); i.hasNext(); ) {
            final SessionID sessionID = i.next();
            // 检查当前 sessionID 是否属于客户端（initiator）会话
            if (isInitiatorSession(sessionID)) {
                try {
                    // 检查当前会话是否为静态会话
                    if (!settings.isSetting(sessionID, SETTING_DYNAMIC_SESSION) || !settings.getBool(sessionID, SETTING_DYNAMIC_SESSION)) {
                        // 根据配置实例化对应的 quickfix.Session 对象（初始化消息存储、日志工厂、数据字典及会话状态机）
                        final Session quickfixSession = createSession(sessionID);
                        initiatorSessions.put(sessionID, quickfixSession);
                    }
                } catch (final Throwable e) {
                    if (continueInitOnError) {
                        LogUtil.logWarning(sessionID, "error during session initialization, continuing...", e);
                    } else {
                        throw e instanceof ConfigError ? (ConfigError) e : new ConfigError(
                                "error during session initialization", e);
                    }
                }
            }
        }
        setSessions(initiatorSessions);
    }

    public void createDynamicSession(SessionID sessionID) throws ConfigError {

        try {
            Session session = createSession(sessionID);
            super.addDynamicSession(session);
            createInitiator(session, isContinueInitOnError());
            startInitiators();
        } catch (final FieldConvertError e) {
            throw new ConfigError(e);
        }
    }

    private int[] getReconnectIntervalInSeconds(SessionID sessionID) throws ConfigError {
        final SessionSettings settings = getSettings();
        if (settings.isSetting(sessionID, Initiator.SETTING_RECONNECT_INTERVAL)) {
            try {
                final String raw = settings.getString(sessionID,
                        Initiator.SETTING_RECONNECT_INTERVAL);
                final int[] ret = SessionSettings.parseSettingReconnectInterval(raw);
                if (ret != null) {
                    return ret;
                }
            } catch (final Throwable e) {
                throw new ConfigError(e);
            }
        }
        return new int[]{30};
    }

    private SocketAddress[] getSocketAddresses(SessionID sessionID) throws ConfigError {
        final SessionSettings settings = getSettings();
        final ArrayList<SocketAddress> addresses = new ArrayList<>();
        for (int index = 0; ; index++) {
            try {
                final String keySuffix = index == 0 ? "" : Integer.toString(index);
                final String protocolKey = Initiator.SETTING_SOCKET_CONNECT_PROTOCOL + keySuffix;
                final String hostKey = Initiator.SETTING_SOCKET_CONNECT_HOST + keySuffix;
                final String portKey = Initiator.SETTING_SOCKET_CONNECT_PORT + keySuffix;
                int transportType = ProtocolFactory.SOCKET;
                if (settings.isSetting(sessionID, protocolKey)) {
                    try {
                        transportType = ProtocolFactory.getTransportType(settings.getString(sessionID, protocolKey));
                    } catch (final IllegalArgumentException e) {
                        // Unknown transport type
                        throw new ConfigError(e);
                    }
                }
                if (settings.isSetting(sessionID, portKey)) {
                    String host;
                    if (!isHostRequired(transportType)) {
                        host = "localhost";
                    } else {
                        host = settings.getString(sessionID, hostKey);
                    }
                    final int port = (int) settings.getLong(sessionID, portKey);
                    addresses.add(ProtocolFactory.createSocketAddress(transportType, host, port));
                } else {
                    break;
                }
            } catch (final FieldConvertError e) {
                throw new ConfigError(e.getMessage(), e);
            }
        }

        return addresses.toArray(new SocketAddress[addresses.size()]);
    }

    private boolean isHostRequired(int transportType) {
        return transportType != ProtocolFactory.VM_PIPE;
    }

    private boolean isInitiatorSession(Object sectionKey) throws ConfigError, FieldConvertError {
        final SessionSettings settings = getSettings();
        return !settings.isSetting((SessionID) sectionKey, SessionFactory.SETTING_CONNECTION_TYPE)
                || settings.getString((SessionID) sectionKey,
                        SessionFactory.SETTING_CONNECTION_TYPE).equals("initiator");
    }

    protected void startInitiators() {
        startSessionTimer();
        for (final IoSessionInitiator initiator : initiators) {
            initiator.start();
        }
    }

    protected void stopInitiators() {
        for (Iterator<IoSessionInitiator> iterator = initiators.iterator(); iterator.hasNext(); ) {
            iterator.next().stop();
            iterator.remove();
        }
        super.stopSessionTimer();
    }

    public Set<IoSessionInitiator> getInitiators() {
        return Collections.unmodifiableSet(initiators);
    }

    public int getQueueSize() {
        final EventHandlingStrategy ehs = getEventHandlingStrategy();
        return ehs == null ? 0 : ehs.getQueueSize();
    }

    protected abstract EventHandlingStrategy getEventHandlingStrategy();


    private static class QFScheduledReconnectThreadFactory implements ThreadFactory {

        private static final AtomicInteger COUNTER = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, QFJ_RECONNECT_THREAD_PREFIX + COUNTER.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        }
    }

}
