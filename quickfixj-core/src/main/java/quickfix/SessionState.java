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

import java.io.IOException;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Used by the session communications code. Not intended to be used by applications. All dynamic data is protected by
 * the session's intrinsic lock. The log and message store implementation must be thread safe.
 */
// QuickFIX/J 内部使用的 final 状态载体类（供 Session 及相关会话通信组件调用，不建议上层业务应用直接调用）。
// 它把一条 FIX 会话在运行期所需的动态状态、锁原语以及底层存储/队列/日志组件聚合在一起
// 会话握手与登出状态跟踪：记录是否为发起方（initiator）、登录/登出消息的发送与接收状态（logonSent、logonReceived、logoutSent、logoutReceived）、登录/登出超时阈值与登出原因（logoutReason）。
// 心跳、测试请求与超时判定：维护心跳间隔（秒与毫秒换算）、最近发包与收包时间、TestRequest 计数器、延迟与超时乘数，并提供 isHeartBeatNeeded()、isTestRequestNeeded()、isTimedOut()、isLogonTimedOut()、isLogoutTimedOut() 等状态判断。
// 序列号并发控制与持久化委托：提供独立的发送序列号锁（senderMsgSeqNumLock）与接收序列号锁（targetMsgSeqNumLock），并将消息读写、序号自增/重置及创建时间查询委托给线程安全的 MessageStore；同时管理 MessageQueue 与空日志兜底实现 NullLog。
// 重传范围（ResendRange）与重置状态管理：记录重传起止序号及分块重传当前终点（currentEndSeqNo），跟踪序列号重置收发标志（resetSent、resetReceived、resetStatePending），以及 FIX 4.4+ Logon 中 NextExpectedMsgSeqNum（Tag 789）的隐式重传状态。

public final class SessionState {
    // 保护动态状态字段的同步锁对象（通常由外部传入 Session 实例自身作为锁对象）。
    private final Object lock;
    // 会话日志记录器；若构造时传入 null，则自动回退为内部 NullLog 实例。
    private final Log log;

    // MessageStore implementation must be thread safe
    // 消息存储接口实例（要求线程安全），负责消息持久化、按序号查询以及发送/接收序列号读写与重置。
    private final MessageStore messageStore;

    // MessageQueue implementation must be thread safe
    // 消息队列接口实例（要求线程安全），用于暂存/调度会话队列消息。
    private final MessageQueue messageQueue;
    // 独立的 ReentrantLock，用于串行化发送方序列号相关的临界区操作（如 Session.sendRaw 期间）。
    private final Lock senderMsgSeqNumLock = new ReentrantLock();
    // 独立的 ReentrantLock，用于串行化接收方序列号相关的临界区操作。
    private final Lock targetMsgSeqNumLock = new ReentrantLock();
    // 标识当前会话是否为发起方（Initiator，为 true 时会主动发 Logon）；为 false 时通常作为接收方（Acceptor）。
    private final boolean initiator;
    // 登录超时时间（毫秒），默认 10000L（10 秒）。
    private long logonTimeoutMs = 10000L;
    // 登出超时时间（毫秒），默认 2000L（2 秒）。
    private long logoutTimeoutMs = 2000L;
    // 是否已发出 Logon（35=A）消息。
    private boolean logonSent;
    // 是否已收到对端 Logon（35=A）消息。
    private boolean logonReceived;
    // 是否已发出 Logout（35=5）消息。
    private boolean logoutSent;
    // 是否已收到对端 Logout（35=5）消息，默认 false。
    private boolean logoutReceived = false;
    // 已发出的未确认 TestRequest（35=1）计数，收到对端消息/心跳后清零。
    private int testRequestCounter;
    // 最近一次发送消息的时间戳（毫秒，基于 SystemTime）。
    private long lastSentTime;
    // 最近一次收到消息的时间戳（毫秒，基于 SystemTime）。
    private long lastReceivedTime;
    // 发送 TestRequest 的延迟乘数，用于计算何时需要发出测试请求。
    private final double testRequestDelayMultiplier;
    // 心跳超时乘数，用于计算连接是否因长时间未收到对端消息而超时。
    private final double heartBeatTimeoutMultiplier;
    // 心跳间隔对应的毫秒数，初始为 Long.MAX_VALUE，随 setHeartBeatInterval 更新。
    private long heartBeatMillis = Long.MAX_VALUE;
    // 心跳间隔（单位：秒）。
    private int heartBeatInterval;
    // 当前生效的重传区间对象，保存全局起止序号与分块重传当前结束序号。
    private final ResendRange resendRange = new ResendRange();
    // 本端是否已发送过序列号重置（ResetSeqNumFlag=Y）。
    private boolean resetSent;
    // 本端是否已收到对端的序列号重置。
    private boolean resetReceived;
    // 登出原因描述文本（对应 Logout 中的 Text 信息）。
    private String logoutReason;

    /**
     * Indicates whether resetting the internal state is still pending.
     * Used when resetting sequence numbers after Logout.
     */
    // 标识内部状态重置是否仍处于待执行状态（例如 Logout 后重置序列号场景），默认 false。
    private boolean resetStatePending = false;

    /*
     * If this is anything other than zero it's the value of the 789/NextExpectedMsgSeqNum tag in the last Logon message sent.
     * It is used to determine if the recipient has enough information (assuming they support 789) to avoid the need
     * for a resend request i.e. they should be resending any necessary missing messages already. This value is used
     * to populate the resendRange if necessary.
     */
    // 保存最近一次发出 Logon 时填入的 Tag 789（NextExpectedMsgSeqNum）值，初始为 0。
    private final AtomicInteger nextExpectedMsgSeqNum = new AtomicInteger(0);
    // 初始化 SessionState 各字段
    public SessionState(Object lock, Log log, int heartBeatInterval, boolean initiator, MessageStore messageStore,
                        MessageQueue messageQueue, double testRequestDelayMultiplier, double heartBeatTimeoutMultiplier) {
        this.lock = lock;
        this.initiator = initiator;
        this.messageStore = messageStore;
        this.messageQueue = messageQueue;
        setHeartBeatInterval(heartBeatInterval);
        this.log = log == null ? new NullLog() : log;
        this.testRequestDelayMultiplier = testRequestDelayMultiplier;
        this.heartBeatTimeoutMultiplier = heartBeatTimeoutMultiplier;
    }
    // 在 lock 同步块内返回当前心跳间隔（秒）
    public int getHeartBeatInterval() {
        synchronized (lock) {
            return heartBeatInterval;
        }
    }
    // 在 lock 同步块内更新 heartBeatInterval（秒），并将 heartBeatMillis 同步更新为 TimeUnit.SECONDS.toMillis(heartBeatInterval)。
    public void setHeartBeatInterval(int heartBeatInterval) {
        synchronized (lock) {
            this.heartBeatInterval = heartBeatInterval;
            this.heartBeatMillis = TimeUnit.SECONDS.toMillis(heartBeatInterval);
        }
    }

    long getHeartBeatMillis() {
        synchronized (lock) {
            return heartBeatMillis;
        }
    }

    public boolean isHeartBeatNeeded() {
        long millisSinceLastSentTime = SystemTime.currentTimeMillis() - getLastSentTime();
        // QFJ-448: allow 10 ms leeway since exact comparison causes skipped heartbeats occasionally
        return millisSinceLastSentTime + 10 > getHeartBeatMillis() && getTestRequestCounter() == 0;
    }

    public boolean isInitiator() {
        return initiator;
    }

    public long getLastReceivedTime() {
        synchronized (lock) {
            return lastReceivedTime;
        }
    }

    public void setLastReceivedTime(long lastReceivedTime) {
        synchronized (lock) {
            this.lastReceivedTime = lastReceivedTime;
        }
    }

    public long getLastSentTime() {
        synchronized (lock) {
            return lastSentTime;
        }
    }

    public void setLastSentTime(long lastSentTime) {
        synchronized (lock) {
            this.lastSentTime = lastSentTime;
        }
    }

    public Log getLog() {
        return log;
    }

    public boolean isLogonAlreadySent() {
        return isInitiator() && isLogonSent();
    }

    public boolean isLogonReceived() {
        synchronized (lock) {
            return logonReceived;
        }
    }

    public void setLogonReceived(boolean logonReceived) {
        synchronized (lock) {
            this.logonReceived = logonReceived;
        }
    }

    public boolean isLogonSendNeeded() {
        return isInitiator() && !isLogonSent();
    }

    public boolean isLogonSent() {
        synchronized (lock) {
            return logonSent;
        }
    }

    public void setLogonSent(boolean logonSent) {
        synchronized (lock) {
            this.logonSent = logonSent;
        }
    }

    public boolean isLogonTimedOut() {
        synchronized (lock) {
            return isLogonSent() && SystemTime.currentTimeMillis() - getLastReceivedTime() >= getLogonTimeoutMs();
        }
    }

    public void setLogonTimeout(int logonTimeout) {
        setLogonTimeoutMs(logonTimeout * 1000L);
    }

    public int getLogonTimeout() {
        return (int) (getLogonTimeoutMs() / 1000L);
    }

    public void setLogoutTimeout(int logoutTimeout) {
        setLogoutTimeoutMs(logoutTimeout * 1000L);
    }

    public int getLogoutTimeout() {
        return (int) (getLogoutTimeoutMs() / 1000L);
    }

    private void setLogoutTimeoutMs(long logoutTimeoutMs) {
        synchronized (lock) {
            this.logoutTimeoutMs = logoutTimeoutMs;
        }
    }

    private long getLogoutTimeoutMs() {
        synchronized (lock) {
            return logoutTimeoutMs;
        }
    }

    private void setLogonTimeoutMs(long logonTimeoutMs) {
        synchronized (lock) {
            this.logonTimeoutMs = logonTimeoutMs;
        }
    }

    private long getLogonTimeoutMs() {
        synchronized (lock) {
            return logonTimeoutMs;
        }
    }

    public boolean isLogoutSent() {
        synchronized (lock) {
            return logoutSent;
        }
    }

    public void setLogoutSent(boolean logoutSent) {
        synchronized (lock) {
            this.logoutSent = logoutSent;
        }
    }

    public boolean isLogoutReceived() {
        synchronized (lock) {
            return logoutReceived;
        }
    }

    public void setLogoutReceived(boolean logoutReceived) {
        synchronized (lock) {
            this.logoutReceived = logoutReceived;
        }
    }

    public boolean isLogoutTimedOut() {
        return isLogoutSent() && ((SystemTime.currentTimeMillis() - getLastSentTime()) >= getLogoutTimeoutMs());
    }

    public MessageStore getMessageStore() {
        return messageStore;
    }

    public MessageQueue getMessageQueue() {
        return messageQueue;
    }

    private int getTestRequestCounter() {
        synchronized (lock) {
            return testRequestCounter;
        }
    }

    public double getTestRequestDelayMultiplier() {
        return testRequestDelayMultiplier;
    }

    public void clearTestRequestCounter() {
        synchronized (lock) {
            testRequestCounter = 0;
        }
    }

    public void incrementTestRequestCounter() {
        synchronized (lock) {
            testRequestCounter++;
        }
    }

    public boolean isTestRequestNeeded() {
        long millisSinceLastReceivedTime = timeSinceLastReceivedMessage();
        return millisSinceLastReceivedTime >= ((1 + testRequestDelayMultiplier) * (getTestRequestCounter() + 1))
                * getHeartBeatMillis();
    }

    private long timeSinceLastReceivedMessage() {
        return SystemTime.currentTimeMillis() - getLastReceivedTime();
    }

    public boolean isTimedOut() {
        long millisSinceLastReceivedTime = timeSinceLastReceivedMessage();
        return millisSinceLastReceivedTime >= (1 + heartBeatTimeoutMultiplier) * getHeartBeatMillis();
    }

    public boolean set(int sequence, String message) throws IOException {
        return messageStore.set(sequence, message);
    }

    public void get(int first, int last, Collection<String> messages) throws IOException {
        messageStore.get(first, last, messages);
    }

    public void lockSenderMsgSeqNum() {
        senderMsgSeqNumLock.lock();
    }

    public void unlockSenderMsgSeqNum() {
        senderMsgSeqNumLock.unlock();
    }

    public void lockTargetMsgSeqNum() {
        targetMsgSeqNumLock.lock();
    }

    public void unlockTargetMsgSeqNum() {
        targetMsgSeqNumLock.unlock();
    }

    public int getNextSenderMsgSeqNum() throws IOException {
        return messageStore.getNextSenderMsgSeqNum();
    }

    public int getNextTargetMsgSeqNum() throws IOException {
        return messageStore.getNextTargetMsgSeqNum();
    }

    public void setNextTargetMsgSeqNum(int sequence) throws IOException {
        messageStore.setNextTargetMsgSeqNum(sequence);
    }

    public void incrNextSenderMsgSeqNum() throws IOException {
        messageStore.incrNextSenderMsgSeqNum();
    }

    public void incrNextTargetMsgSeqNum() throws IOException {
        messageStore.incrNextTargetMsgSeqNum();
    }

    public Date getCreationTime() throws IOException {
        return messageStore.getCreationTime();
    }

    public boolean isResetNeeded() throws IOException {
        return getNextSenderMsgSeqNum() != 1 || getNextTargetMsgSeqNum() != 1;
    }

    public void reset() {
        try {
            messageStore.reset();
        } catch (IOException e) {
            throw new RuntimeError(e);
        }
    }

    public void setResendRange(int low, int high) {
        synchronized (lock) {
            resendRange.setBeginSeqNo(low);
            resendRange.setEndSeqNo(high);
        }
    }

    public void setResendRange(int low, int high, int currentResend) {
        synchronized (lock) {
            resendRange.setBeginSeqNo(low);
            resendRange.setEndSeqNo(high);
            resendRange.setCurrentEndSeqNo(currentResend);
        }
    }

    public boolean isResendRequested() {
        synchronized (lock) {
            return !(resendRange.getBeginSeqNo() == 0 && resendRange.getEndSeqNo() == 0);
        }
    }

    public ResendRange getResendRange() {
        synchronized (lock) {
            return resendRange;
        }
    }

    public boolean isResetReceived() {
        synchronized (lock) {
            return resetReceived;
        }
    }

    public void setResetReceived(boolean resetReceived) {
        synchronized (lock) {
            this.resetReceived = resetReceived;
        }
    }

    public boolean isResetSent() {
        synchronized (lock) {
            return resetSent;
        }
    }

    public void setResetSent(boolean resetSent) {
        synchronized (lock) {
            this.resetSent = resetSent;
        }
    }
    
    public boolean isResetStatePending() {
        synchronized (lock) {
            return resetStatePending;
        }
    }

    public void setResetStatePending(boolean resetStatePending) {
        synchronized (lock) {
            this.resetStatePending = resetStatePending;
        }
    }


    /**
     * No actual resend request has occurred but at logon we populated tag 789 so that the other side knows we
     * are missing messages without an explicit resend request and should immediately reply with the missing
     * messages.
     *
     * This is expected to be called only in the scenario where target is too high on logon and tag 789 is supported.
     */
    public void setResetRangeFromLastExpectedLogonNextSeqNumLogon() {
        synchronized (lock) {
            // we have already requested all msgs from nextExpectedMsgSeqNum to infinity
            setResendRange(getLastExpectedLogonNextSeqNum(), 0);
            // clean up the variable (not really needed)
            setLastExpectedLogonNextSeqNum(0);
        }
    }

    /**
     * @param lastExpectedLogonNextSeqNum
     *
     * This method is thread safe (atomic set).
     */
    public void setLastExpectedLogonNextSeqNum(int lastExpectedLogonNextSeqNum) {
        this.nextExpectedMsgSeqNum.set(lastExpectedLogonNextSeqNum);
    }

    /**
     * @return nextExpectedMsgSeqNum
     *
     * This method is thread safe (atomic get).
     */
    public int getLastExpectedLogonNextSeqNum() {
        return this.nextExpectedMsgSeqNum.get();
    }

    /**
     * @return true if we populated tag 789 at logon and our sequence
     * numbers don't line up we are in an implicit resend mode.
     *
     * This method is thread safe (atomic get).
     */
    public boolean isExpectedLogonNextSeqNumSent() {
        return this.nextExpectedMsgSeqNum.get() != 0;
    }

    public void setLogoutReason(String reason) {
        synchronized (lock) {
            logoutReason = reason;
        }
    }

    public String getLogoutReason() {
        synchronized (lock) {
            return logoutReason;
        }
    }

    public void clearLogoutReason() {
        synchronized (lock) {
            logoutReason = "";
        }
    }

    public Object getLock() {
        return lock;
    }

    public Calendar getCreationTimeCalendar() throws IOException {
        return messageStore.getCreationTimeCalendar();
    }

    private final static class NullLog implements Log {
        public void onOutgoing(String message) {
        }

        public void onIncoming(String message) {
        }

        public void onEvent(String text) {
        }

        public void onErrorEvent(String text) {
        }

        public void clear() {
        }
    }

    /**
     * The resend range when sending a resend request.
     * If a gap is detected and messages from x to y are needed, the received messages are checked against the values x and y that are stored in the resendRange.
     * Some FIX engines do not support resendRequest range greater than a given value. There, in this case, the ResendRequests have to be splitted.
     * E.g.: CME will reject any resend request for more than 2500 messages.
     * The solution is to send resend requests with smaller range until the global range has been requested.
     *
     * The resendRange contains 3 values:
     * <ol>
     * <li>the begin index of the global resend request</li>
     * <li>the last index of the global resend request</li>
     * <li>the current last index of the splitted sub resend request</li>
     * </ol>
     */
    public static class ResendRange {

        int beginSeqNo = 0;
        int endSeqNo = 0;
        int currentEndSeqNo = 0;

        public int getBeginSeqNo() {
            return beginSeqNo;
        }

        public void setBeginSeqNo(int beginSeqNo) {
            this.beginSeqNo = beginSeqNo;
        }

        public int getEndSeqNo() {
            return endSeqNo;
        }

        public void setEndSeqNo(int endSeqNo) {
            this.endSeqNo = endSeqNo;
        }

        public int getCurrentEndSeqNo() {
            return currentEndSeqNo;
        }

        public void setCurrentEndSeqNo(int currentEndSeqNo) {
            this.currentEndSeqNo = currentEndSeqNo;
        }

        public boolean isChunkedResendRequest() {
            return getCurrentEndSeqNo() > 0;
        }
    }
}
