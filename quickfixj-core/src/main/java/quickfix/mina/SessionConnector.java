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

import org.apache.mina.core.filterchain.IoFilterChainBuilder;
import org.apache.mina.core.session.IoSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import quickfix.ConfigError;
import quickfix.Connector;
import quickfix.ExecutorFactory;
import quickfix.FieldConvertError;
import quickfix.LogUtil;
import quickfix.Session;
import quickfix.SessionFactory;
import quickfix.SessionID;
import quickfix.SessionSettings;
import quickfix.field.converter.IntConverter;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.mina.core.future.CloseFuture;
import org.apache.mina.core.service.IoService;

/**
 * An abstract base class for acceptors and initiators. Provides support for common functionality and also serves as an
 * abstraction where the code doesn't need to make the acceptor/initiator distinction.
 */
// 现了 Connector 接口，并基于 Apache MINA 网络框架为 Acceptor（服务端）和 Initiator（客户端）提供公共支撑能力。
// 核心职责包括：
// 统一管理 FIX 会话集合：维护 SessionID -> Session 的并发映射（ConcurrentHashMap），支持批量设置、动态增删会话、查询会话列表及登录状态，并在会话集合变化时触发 JavaBeans 属性变更通知（PropertyChangeSupport）。
// 会话周期与登出控制：提供批量登出（logoutAllSessions）、等待登出超时断开（waitForLogout）以及优雅/强制关闭底层 MINA IoSession 与释放 IoService（closeManagedSessionsAndDispose）的能力。
// 每秒会话定时器（SessionTimer）：通过单线程守护定时调度器（SCHEDULED_EXECUTOR），每隔 1000ms 调用各 Session.next() 驱动心跳、重连、超时检测等周期性逻辑，并支持通过外部 ExecutorFactory 接管执行线程（如 JEE/容器托管线程场景）。
//
public abstract class SessionConnector implements Connector {
    // 默认队列容量常量（值为 10000），供子类或相关队列机制作为默认容量参考。
    protected static final int DEFAULT_QUEUE_CAPACITY = 10000;
    // 当会话集合通过 setSessions、addDynamicSession 或 removeDynamicSession 发生变化时，作为 PropertyChangeSupport.firePropertyChange(...) 的属性名传入。
    public static final String SESSIONS_PROPERTY = "sessions";
    // 用于在 MINA 的 IoSession 属性或上下文中关联/标识对应的 QuickFIX Session。
    public static final String QF_SESSION = "QF_SESSION";
    // 复位/重建 I/O 连接器的标识常量（"QFJ_RESET_IO_CONNECTOR"）
    // 用于在会话或连接层需要重置底层 I/O 连接器时传递控制信号/属性键。
    public static final String QFJ_RESET_IO_CONNECTOR = "QFJ_RESET_IO_CONNECTOR";

    protected final Logger log = LoggerFactory.getLogger(getClass());

    protected final PropertyChangeSupport propertyChangeSupport = new PropertyChangeSupport(this);
    // 线程安全的会话注册表，键为 SessionID，值为对应的 Session 实例，记录当前连接器管理的所有会话。
    private final Map<SessionID, Session> sessions = new ConcurrentHashMap<>();
    // 保存传入的 FIX 会话配置对象（SessionSettings），供创建会话、读取数值配置及判断初始化容错策略使用。
    private final SessionSettings settings;
    // 负责根据 SessionID 和 SessionSettings 实例化 Session 对象。
    private final SessionFactory sessionFactory;
    // 类级别的静态单线程定时调度器，使用守护线程工厂 QFTimerThreadFactory 创建线程，用于周期性执行会话定时器任务。
    private static final ScheduledExecutorService SCHEDULED_EXECUTOR = Executors
            .newSingleThreadScheduledExecutor(new QFTimerThreadFactory());
    // 当前启动的会话定时任务的异步句柄（ScheduledFuture），用于检查定时器是否正在运行以及在停止时取消调度。
    private ScheduledFuture<?> sessionTimerFuture;
    // 可选的 MINA IoFilterChainBuilder，允许外部或子类定制 MINA 的 IoFilterChain（如添加 SSL、日志或自定义编解码过滤器）。
    private IoFilterChainBuilder ioFilterChainBuilder;
    // 长生命周期任务执行器
    // 用于承载长周期异步任务（如容器/WorkManager 托管线程）
    protected Executor longLivedExecutor;
    // 短生命周期任务执行器
    protected Executor shortLivedExecutor;

    public SessionConnector(SessionSettings settings, SessionFactory sessionFactory) throws ConfigError {
        this.settings = settings;
        this.sessionFactory = sessionFactory;
        if (settings == null) {
            throw new ConfigError("no settings");
        }
    }

    /**
     * <p>
     * Supplies the Executors to be used for all message processing and timer activities. This will override the default
     * behavior which uses internally created Threads. This enables scenarios such as a ResourceAdapter to supply the
     * WorkManager (when adapted to the Executor API) so that all Application call-backs occur on container managed
     * threads.
     * </p>
     * <p>
     * If using external Executors, this method should be called immediately after the constructor. Once set, the
     * Executors cannot be changed.
     * </p>
     *
     * @param executorFactory See {@link ExecutorFactory} for detailed requirements.
     */
    // 注入外部 ExecutorFactory，获取 longLivedExecutor 与 shortLivedExecutor 以覆盖默认线程行为
    public void setExecutorFactory(ExecutorFactory executorFactory) {
        if (longLivedExecutor != null || shortLivedExecutor != null) {
            throw new IllegalStateException("Optional ExecutorFactory has already been set.  It cannot be changed once set.");
        }
        longLivedExecutor = executorFactory.getLongLivedExecutor();
        shortLivedExecutor = executorFactory.getShortLivedExecutor();
    }

    public void addPropertyChangeListener(PropertyChangeListener listener) {
        propertyChangeSupport.addPropertyChangeListener(listener);
    }

    public void removePropertyChangeListener(PropertyChangeListener listener) {
        propertyChangeSupport.removePropertyChangeListener(listener);
    }
    // 清空当前会话映射，再将传入 sessions 全部放入 this.sessions，
    // 最后触发 SESSIONS_PROPERTY（"sessions"）的属性变更事件。
    protected void setSessions(Map<SessionID, Session> sessions) {
        clearConnectorSessions();
        this.sessions.putAll(sessions);
        propertyChangeSupport.firePropertyChange(SESSIONS_PROPERTY, null, sessions);
    }

    /**
     * Will remove all Sessions from the SessionConnector's Session map.
     * Please make sure that these Sessions were unregistered before via
     * Session.unregisterSessions().
     */
    // 清空 this.sessions 映射中的所有条目
    protected void clearConnectorSessions() {
        this.sessions.clear();
    }

    /**
     * Get the list of session managed by this connector.
     *
     * @return list of quickfix.Session objects
     * @see quickfix.Session
     */
    // 返回当前连接器管理的所有 Session 对象的新 ArrayList 副本
    public List<Session> getManagedSessions() {
        return new ArrayList<>(sessions.values());
    }

    /**
     * This is for subclasses to directly access the session map.
     *
     * @return a map of sessions keys by session ID
     */
    // 返回 this.sessions 的不可修改视图
    protected Map<SessionID, Session> getSessionMap() {
        return Collections.unmodifiableMap(sessions);
    }

    /**
     * Return the list of session identifiers of sessions managed
     * by this connector. Should be called getSessionIDs but the
     * current name is retained for QF/JNI compatibility.
     *
     * @return list of session identifiers
     */
    // 实现 Connector 接口的方法，返回当前连接器管理的所有会话标识符（SessionID）组成的 ArrayList。
    public ArrayList<SessionID> getSessions() {
        return new ArrayList<>(sessions.keySet());
    }
    // 动态添加一个 Session 到 sessions 映射，记录调试日志，并触发 SESSIONS_PROPERTY 属性变更事件
    public void addDynamicSession(Session inSession) {
        sessions.put(inSession.getSessionID(), inSession);
        log.debug("adding session for {}", inSession.getSessionID());
        propertyChangeSupport.firePropertyChange(SESSIONS_PROPERTY, null, sessions);
    }
    // 根据 SessionID 从 sessions 映射中移除动态会话，记录调试日志，并触发 SESSIONS_PROPERTY 属性变更事件。
    public void removeDynamicSession(SessionID inSessionID) {
        sessions.remove(inSessionID);
        log.debug("removing session for {}", inSessionID);
        propertyChangeSupport.firePropertyChange(SESSIONS_PROPERTY, null, sessions);
    }

    public SessionSettings getSettings() {
        return settings;
    }
    // 委托 sessionFactory.create(sessionID, settings) 创建指定 SessionID 对应的 Session 实例，配置异常时抛出 ConfigError。
    protected Session createSession(SessionID sessionID) throws ConfigError {
        return sessionFactory.create(sessionID, settings);
    }

    protected int getIntSetting(String key) throws ConfigError {
        try {
            return IntConverter.convert(settings.getString(key));
        } catch (FieldConvertError e) {
            throw (ConfigError) new ConfigError(e.getMessage()).fillInStackTrace();
        }
    }

    /**
     * Check if we have at least one session and that all the sessions are logged on
     *
     * @return false if no session or at least one session is not logged on
     */
    public boolean isLoggedOn() {
        // if no session, not logged on
        if (sessions.isEmpty())
            return false;
        for (Session session : sessions.values()) {
            // at least one session not logged on
            if (!session.isLoggedOn())
                return false;
        }
        // all the sessions are logged on
        return true;
    }

    /**
     * Check if we have at least one session and that at least one session is logged on.
     *
     * @return false if no sessions exist or all sessions are logged off, true otherwise
     */
    //visible for testing only
    boolean anyLoggedOn() {
        // if no session, not logged on
        if (sessions.isEmpty())
            return false;
        for (Session session : sessions.values()) {
            // at least one session logged on
            if (session.isLoggedOn())
                return true;
        }
        // no sessions are logged on
        return false;
    }

    private Set<quickfix.Session> getLoggedOnSessions() {
        Set<quickfix.Session> loggedOnSessions = new HashSet<>(sessions.size());
        for (Session session : sessions.values()) {
            if (session.isLoggedOn()) {
                loggedOnSessions.add(session);
            }
        }
        return loggedOnSessions;
    }

    protected void logoutAllSessions(boolean forceDisconnect) {
        log.info("Logging out all sessions");
        for (Session session : sessions.values()) {
            try {
                session.logout();
            } catch (Throwable e) {
                LogUtil.logThrowable(session.getLog(), "Error during logout", e);
            }
        }

        if (anyLoggedOn()) {
            if (forceDisconnect) {
                for (Session session : sessions.values()) {
                    try {
                        if (session.isLoggedOn()) {
                            session.disconnect("Forcibly disconnecting session", false);
                        }
                    } catch (Throwable e) {
                        LogUtil.logThrowable(session.getLog(), "Error during disconnect", e);
                    }
                }
            } else {
                waitForLogout();
            }
        }
    }

    protected void waitForLogout() {
        long start = System.currentTimeMillis();
        Set<Session> loggedOnSessions;
        while (!(loggedOnSessions = getLoggedOnSessions()).isEmpty()) {
            try {
                Thread.sleep(100L);
            } catch (InterruptedException e) {
                log.error(e.getMessage(), e);
                Thread.currentThread().interrupt();
            }
            final long elapsed = System.currentTimeMillis() - start;
            Iterator<Session> sessionItr = loggedOnSessions.iterator();
            while (sessionItr.hasNext()) {
                Session session = sessionItr.next();
                if (elapsed >= session.getLogoutTimeout() * 1000L) {
                    try {
                        session.disconnect("Logout timeout, force disconnect", false);
                    } catch (IOException e) {
                        log.error(e.getMessage(), e);
                    }
                    sessionItr.remove();
                }
            }
            // Be sure we don't look forever
            if (elapsed > 60000L) {
                log.warn("Stopping session logout wait after 1 minute");
                break;
            }
        }
    }

    protected void startSessionTimer() {
        // Check if a session timer is already running to avoid creating multiple timers
        if (checkSessionTimerRunning()) {
            return;
        }
        Runnable timerTask = new SessionTimerTask();
        if (shortLivedExecutor != null) {
            timerTask = new DelegatingTask(timerTask, shortLivedExecutor);
        }
        sessionTimerFuture = SCHEDULED_EXECUTOR.scheduleAtFixedRate(timerTask, 0, 1000L,
                TimeUnit.MILLISECONDS);
        log.info("SessionTimer started");
    }

    protected void stopSessionTimer() {
        if (sessionTimerFuture != null) {
            if (sessionTimerFuture.cancel(true))
                log.info("SessionTimer canceled");
        }
    }

    // visible for testing
    boolean checkSessionTimerRunning() {
        if (sessionTimerFuture != null) {
            return !sessionTimerFuture.isDone();
        }
        return false;
    }

    protected ScheduledExecutorService getScheduledExecutorService() {
        return SCHEDULED_EXECUTOR;
    }

    private class SessionTimerTask implements Runnable {
        @Override
        public void run() {
            try {
                for (Session session : sessions.values()) {
                    try {
                        session.next();
                    } catch (IOException e) {
                        LogUtil.logThrowable(session.getLog(), "Error in session timer processing", e);
                    }
                }
            } catch (Throwable e) {
                log.error("Error during timer processing", e);
            }
        }
    }

    /**
     * Delegates QFJ Timer Task to an Executor and blocks the QFJ Timer Thread until
     * the Task execution completes.
     */
    static final class DelegatingTask implements Runnable {

        private final BlockingSupportTask delegate;
        private final Executor executor;

        DelegatingTask(Runnable delegate, Executor executor) {
            this.delegate = new BlockingSupportTask(delegate);
            this.executor = executor;
        }

        @Override
        public void run() {
            executor.execute(delegate);
            try {
                delegate.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        static final class BlockingSupportTask implements Runnable {

            private final CountDownLatch latch = new CountDownLatch(1);
            private final Runnable delegate;

            BlockingSupportTask(Runnable delegate) {
                this.delegate = delegate;
            }

            @Override
            public void run() {
                Thread currentThread = Thread.currentThread();
                String threadName = currentThread.getName();
                try {
                    currentThread.setName("QFJ Timer (" + threadName + ")");
                    delegate.run();
                } finally {
                    latch.countDown();
                    currentThread.setName(threadName);
                }
            }

            void await() throws InterruptedException {
                latch.await();
            }
        }
    }

    private static class QFTimerThreadFactory implements ThreadFactory {

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "QFJ Timer");
            thread.setDaemon(true);
            return thread;
        }
    }

    /**
     * Allows a custom IOFilterChainBuilder to be added to the session connector. This will allow modification of the
     * MINA filter chain. Modifying the filter chain can be useful for logging, encryption/SSL and other purposes. The
     * FIX codec filter name can be used to for inserting custom filters before or after the FIX message codec.
     *
     * @param ioFilterChainBuilder
     * @see IoFilterChainBuilder
     */
    public void setIoFilterChainBuilder(IoFilterChainBuilder ioFilterChainBuilder) {
        this.ioFilterChainBuilder = ioFilterChainBuilder;
    }

    protected IoFilterChainBuilder getIoFilterChainBuilder() {
        return ioFilterChainBuilder;
    }

    /**
     * Closes all managed sessions of an Initiator/Acceptor.
     *
     * @param ioService        Acceptor or Initiator implementation
     * @param awaitTermination whether to wait for underlying ExecutorService to terminate
     * @param logger           used for logging WARNING when IoSession could not be closed
     */
    public static void closeManagedSessionsAndDispose(IoService ioService, boolean awaitTermination, Logger logger) {
        Map<Long, IoSession> managedSessions = ioService.getManagedSessions();
        for (IoSession ioSession : managedSessions.values()) {
            if (!ioSession.isClosing()) {
                CloseFuture closeFuture = ioSession.closeNow();
                boolean completed = false;
                try {
                    completed = closeFuture.await(1000, TimeUnit.MILLISECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } finally {
                    if (!completed) {
                        logger.warn("Could not close IoSession {}", ioSession);
                    }
                }
            }
        }
        if (!ioService.isDisposing()) {
            ioService.dispose(awaitTermination);
        }
    }

    protected boolean isContinueInitOnError() {
        try {
            return settings.getBoolOrDefault(SessionFactory.SETTING_CONTINUE_INIT_ON_ERROR, false);
        } catch (FieldConvertError | ConfigError ex) {
            // ignore and return default
        }
        return false;
    }

}
