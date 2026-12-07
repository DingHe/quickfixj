/*
 ******************************************************************************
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

import quickfix.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static quickfix.mina.QueueTrackers.newDefaultQueueTracker;
import static quickfix.mina.QueueTrackers.newMultiSessionWatermarkTracker;

/**
 * Processes messages for all sessions in a single thread.
 */
// quickfix.mina.SingleThreadedEventHandlingStrategy 是 EventHandlingStrategy 接口的单线程事件处理策略实现类。
// 核心职责包括：
// 单线程串行处理所有会话消息：将关联 SessionConnector 下所有 Session 接收到的消息/事件放入单一阻塞队列（BlockingQueue<SessionMessageEvent>），由单个消息处理线程按到达顺序逐条调用 session.next(message) 处理，从而天然避免多会话并发处理带来的竞态与乱序问题。
// 队列容量与高低水位背压跟踪：支持两种构造方式——固定容量队列（LinkedBlockingQueue<>(queueCapacity)）或无界队列结合高低水位跟踪器（newMultiSessionWatermarkTracker），通过 QueueTracker 统一管理入队、出队与水位控制。
// 处理线程生命周期管理与执行器适配：通过 blockInThread() 与 stopHandlingMessages(...) 控制处理线程的启动、停止与可选等待（join），并借助 ThreadAdapter（及其 RunnableWrapper / DedicatedThreadExecutor）兼容外部注入的 Executor 与传统 Thread 语义。
// 优雅停机与会话定时器收尾：停止时向所有会话投递 END_OF_STREAM 哨兵并置 isStopped = true，在处理完残余事件后，当没有会话处于登录状态或停机超时超过 5000ms 时停止连接器的会话定时器。

public class SingleThreadedEventHandlingStrategy implements EventHandlingStrategy {
    // 单线程消息处理器的线程名称常量（"QFJ Message Processor"），用于日志输出以及创建专用守护线程时的线程命名。
    public static final String MESSAGE_PROCESSOR_THREAD_NAME = "QFJ Message Processor";
    // 存放待处理 SessionMessageEvent 事件的阻塞队列
    private final BlockingQueue<SessionMessageEvent> eventQueue;
    // 队列跟踪器，封装对 eventQueue 的 put、poll、drainTo 操作，并负责默认跟踪或按会话维度的高低水位背压控制。
    private final QueueTracker<SessionMessageEvent> queueTracker;
    // 绑定的 SessionConnector 实例，用于获取所有会话、记录日志、查询登录状态以及停止会话定时器。
    private final SessionConnector sessionConnector;
    // 当前运行消息处理循环的 ThreadAdapter 引用，使用 volatile 保证跨线程可见性，用于状态检查（isAlive）与线程等待（join）。
    private volatile ThreadAdapter messageProcessingThread;
    // 停止状态标志位，使用 volatile 保证多线程读写可见性；控制 onMessage 对 END_OF_STREAM 的过滤以及 block() 循环的退出与残余事件排空。
    private volatile boolean isStopped;
    // 若设置了该执行器，ThreadAdapter 将任务交由它执行；若为 null，则退化为 DedicatedThreadExecutor 创建独立守护线程运行。
    private Executor executor;
    // 记录进入停止状态（isStopped == true）时的时间戳（毫秒），用于判断等待会话登出是否已超过 5000ms 宽限时间。
    private long stopTime = 0L;

    public SingleThreadedEventHandlingStrategy(SessionConnector connector, int queueCapacity) {
        sessionConnector = connector;
        eventQueue = new LinkedBlockingQueue<>(queueCapacity);
        queueTracker = newDefaultQueueTracker(eventQueue);
    }

    public SingleThreadedEventHandlingStrategy(SessionConnector connector, int queueLowerWatermark, int queueUpperWatermark) {
        sessionConnector = connector;
        eventQueue = new LinkedBlockingQueue<>();
        if (queueLowerWatermark > 0 && queueUpperWatermark > 0) {
            queueTracker = newMultiSessionWatermarkTracker(eventQueue, queueLowerWatermark, queueUpperWatermark,
                    evt -> evt.quickfixSession);
        } else {
            queueTracker = newDefaultQueueTracker(eventQueue);
        }
    }

    public void setExecutor(Executor executor) {
        this.executor = executor;
    }

    @Override
    public void onMessage(Session quickfixSession, Message message) {
        if (message == END_OF_STREAM && isStopped) {
            return;
        }
        // 放入队列
        try {
            queueTracker.put(new SessionMessageEvent(quickfixSession, message));
        } catch (InterruptedException e) {
            isStopped = true;
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public SessionConnector getSessionConnector() {
        return sessionConnector;
    }
    // 消息处理主循环
    private void block() {
        while (true) {
            synchronized (this) {
                if (isStopped) {
                    if (!eventQueue.isEmpty()) {
                        final List<SessionMessageEvent> tempList = new ArrayList<>(eventQueue.size());
                        // 先将 eventQueue 中剩余事件通过 queueTracker.drainTo(tempList) 全部取出并逐个调用 event.processMessage() 处理完毕；
                        queueTracker.drainTo(tempList);
                        for (SessionMessageEvent event : tempList) {
                            event.processMessage();
                        }
                    }
                    if (stopTime == 0) {
                        stopTime = SystemTime.currentTimeMillis();
                    }
                    if (!sessionConnector.isLoggedOn() || SystemTime.currentTimeMillis() - stopTime > 5000L) {
                        sessionConnector.stopSessionTimer();
                        // reset the stoptime
                        stopTime = 0;
                    }
                    return;
                }
            }
            // 若未停止，则调用 getMessage() 取出事件并执行 event.processMessage()
            try {
                SessionMessageEvent event = getMessage();
                if (event != null) {
                    event.processMessage();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private SessionMessageEvent getMessage() throws InterruptedException {
        return queueTracker.poll(THREAD_WAIT_FOR_MESSAGE_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Start handling of messages by message processor thread.
     * If thread is still alive, an attempt is made to stop it.
     * An IllegalStateException is thrown if stopping the old thread
     * was not successful.
     *
     * This method must not be called by several threads concurrently.
     */
    public void blockInThread() {
        if (messageProcessingThread != null && messageProcessingThread.isAlive()) {
            sessionConnector.log.warn("Trying to stop still running {}", MESSAGE_PROCESSOR_THREAD_NAME);
            stopHandlingMessages(true);
            if (messageProcessingThread.isAlive()) {
                throw new IllegalStateException("Still running " + MESSAGE_PROCESSOR_THREAD_NAME + " could not be stopped!");
            }
        }

        startHandlingMessages();
        messageProcessingThread = new ThreadAdapter(() -> {
            sessionConnector.log.info("Started {}", MESSAGE_PROCESSOR_THREAD_NAME);
            block();
            sessionConnector.log.info("Stopped {}", MESSAGE_PROCESSOR_THREAD_NAME);
        }, MESSAGE_PROCESSOR_THREAD_NAME, executor);
        messageProcessingThread.setDaemon(true);
        messageProcessingThread.start();
    }

    private static class SessionMessageEvent {
        private final Session quickfixSession;
        private final Message message;

        public SessionMessageEvent(Session session, Message message) {
            this.message = message;
            quickfixSession = session;
        }

        public void processMessage() {
            try {
                quickfixSession.next(message);
            } catch (Throwable e) {
                LogUtil.logThrowable(quickfixSession.getSessionID(), e.getMessage(), e);
            }
        }
    }

    private synchronized void startHandlingMessages() {
        isStopped = false;
    }

    /**
     * Stops processing of messages without waiting for message processing
     * thread to finish.
     * 
     * It is advised to call stopHandlingMessages(true) instead of this method.
     */
    public synchronized void stopHandlingMessages() {
        for (Session session : sessionConnector.getSessionMap().values()) {
            onMessage(session, END_OF_STREAM);
        }
        isStopped = true;
    }

    /**
     * Stops processing of messages and optionally waits for message processing
     * thread to finish.
     *
     * @param join true to wait for thread to finish
     */
    public void stopHandlingMessages(boolean join) {
        stopHandlingMessages();
        if (join) {
            try {
                if (messageProcessingThread != null) {
                    messageProcessingThread.join();
                }
            } catch (InterruptedException e) {
                sessionConnector.log.warn("{} interrupted.", MESSAGE_PROCESSOR_THREAD_NAME);
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public int getQueueSize() {
        return eventQueue.size();
    }

    @Override
    public int getQueueSize(SessionID sessionID) {
        // we only have one queue for all sessions
        return getQueueSize();
    }

    /**
     * A stand-in for the Thread class that delegates to an Executor.
     * Implements all the API required by pre-existing QFJ code.
     */
    static final class ThreadAdapter {

        private final Executor executor;
        private final RunnableWrapper wrapper;

        ThreadAdapter(Runnable command, String name, Executor executor) {
            wrapper = new RunnableWrapper(command, name);
            this.executor = executor != null ? executor : new DedicatedThreadExecutor(name);
        }

        public void join() throws InterruptedException {
            wrapper.join();
        }

        public void setDaemon(boolean b) {
            /* No-Op. Already set for DedicatedThreadExecutor. Not relevant for externally supplied Executors. */
        }

        public boolean isAlive() {
            return wrapper.isAlive();
        }

        public void start() {
            executor.execute(wrapper);
        }

        /**
         * Provides the Thread::join and Thread::isAlive semantics on the nested Runnable.
         */
        static final class RunnableWrapper implements Runnable {

            private final CountDownLatch latch = new CountDownLatch(1);
            private final Runnable command;
            private final String name;

            public RunnableWrapper(Runnable command, String name) {
                this.command = command;
                this.name = name;
            }

            @Override
            public void run() {
                Thread currentThread = Thread.currentThread();
                String threadName = currentThread.getName();
                try {
                    if (!name.equals(threadName)) {
                        currentThread.setName(name + " (" + threadName + ")");
                    }
                    command.run();
                } finally {
                    latch.countDown();
                    currentThread.setName(threadName);
                }
            }

            public void join() throws InterruptedException {
                latch.await();
            }

            public boolean isAlive() {
                return latch.getCount() > 0;
            }
        }

        /**
         * An Executor that uses its own dedicated Thread.
         * Provides equivalent behavior to the prior non-Executor approach.
         */
        static final class DedicatedThreadExecutor implements Executor {

            private final String name;
            private Thread thread;

            DedicatedThreadExecutor(String name) {
                this.name = name;
            }

            @Override
            public void execute(Runnable command) {
                thread = new Thread(command, name);
                thread.setDaemon(true);
                thread.start();
            }
        }

    }

}
