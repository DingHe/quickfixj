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

package quickfix.examples.banzai;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;

import javax.swing.JFrame;
import javax.swing.UIManager;

import org.quickfixj.jmx.JmxExporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import quickfix.DefaultMessageFactory;
import quickfix.FileStoreFactory;
import quickfix.Initiator;
import quickfix.LogFactory;
import quickfix.MessageFactory;
import quickfix.MessageStoreFactory;
import quickfix.ScreenLogFactory;
import quickfix.Session;
import quickfix.SessionID;
import quickfix.SessionSettings;
import quickfix.SocketInitiator;
import quickfix.examples.banzai.ui.BanzaiFrame;

/**
 * Entry point for the Banzai application.
 */
public class Banzai {
    // 进程关闭同步闭锁（初始计数为 1）
    // 在 main 方法中调用 shutdownLatch.await() 阻塞主线程，防止非守护线程或后台线程退出导致 JVM 提前结束
    // 当其他组件或逻辑调用 stop() 执行 countDown() 时，主线程解除阻塞并继续向后执行直至退出。
    private static final CountDownLatch shutdownLatch = new CountDownLatch(1);

    private static final Logger log = LoggerFactory.getLogger(Banzai.class);
    // 保存当前创建的 Banzai 单例引用
    // 供其他类通过静态方法 Banzai.get() 获取当前应用实例
    private static Banzai banzai;
    // 标记底层 FIX Initiator 是否已经执行过 start() 启动。
    // 首次调用 logon() 时会根据此标志决定是启动连接线程还是对已有会话发起登录
    private boolean initiatorStarted = false;
    // 持有 QuickFIX/J 的发起方实例（运行时实际赋值为 SocketInitiator）
    // 负责管理网络连接、心跳、重连以及所有客户端 FIX Session 的生命周期。
    private Initiator initiator = null;
    // 持有 Banzai 应用程序的主 Swing 窗口引用（运行时实际赋值为 BanzaiFrame），
    // 展示订单表、成交表和下单/会话操作界面，并可通过 getFrame() 对外暴露。
    private JFrame frame = null;

    public Banzai(String[] args) throws Exception {
        InputStream inputStream = null;
        // 若 args.length == 0，从类路径加载同包下的 banzai.cfg
        if (args.length == 0) {
            inputStream = Banzai.class.getResourceAsStream("banzai.cfg");
        // 若 args.length == 1，从文件系统打开 args[0] 指定的配置文件
        } else if (args.length == 1) {
            inputStream = new FileInputStream(args[0]);
        }
        if (inputStream == null) {
            System.out.println("usage: " + Banzai.class.getName() + " [configFile].");
            return;
        }
        // 使用 SessionSettings 解析配置文件内容，随后关闭 inputStream。
        SessionSettings settings = new SessionSettings(inputStream);
        inputStream.close();
        // 读取系统属性
        // 决定是否记录心跳（Heartbeat）消息日志。
        boolean logHeartbeats = Boolean.valueOf(System.getProperty("logHeartbeats", "true"));

        OrderTableModel orderTableModel = orderTableModel();
        ExecutionTableModel executionTableModel = executionTableModel();
        // 构建业务与 FIX 工厂组件
        BanzaiApplication application = application(orderTableModel, executionTableModel);
        MessageStoreFactory messageStoreFactory = new FileStoreFactory(settings);
        LogFactory logFactory = new ScreenLogFactory(true, true, true, logHeartbeats);
        MessageFactory messageFactory = new DefaultMessageFactory();
        // 创建并注册 Initiator
        initiator = new SocketInitiator(application, messageStoreFactory, settings, logFactory,
                messageFactory);

        JmxExporter exporter = new JmxExporter();
        exporter.register(initiator);
        // 初始化主界面
        // 将默认关闭行为设为 JFrame.EXIT_ON_CLOSE。
        frame = new BanzaiFrame(orderTableModel, executionTableModel, application);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
    }

    protected OrderTableModel orderTableModel() {
        return new OrderTableModel();
    }
    
    protected ExecutionTableModel executionTableModel() {
        return new ExecutionTableModel();
    }
    
    protected BanzaiApplication application(OrderTableModel orderTableModel, ExecutionTableModel executionTableModel) {
        return new BanzaiApplication(orderTableModel, executionTableModel);
    }
    
    public synchronized void logon() {
        if (!initiatorStarted) {
            try {
                initiator.start();
                initiatorStarted = true;
            } catch (Exception e) {
                log.error("Logon failed", e);
            }
        } else {
            for (SessionID sessionId : initiator.getSessions()) {
                Session.lookupSession(sessionId).logon();
            }
        }
    }

    public void logout() {
        for (SessionID sessionId : initiator.getSessions()) {
            Session.lookupSession(sessionId).logout("user requested");
        }
    }

    public void stop() {
        shutdownLatch.countDown();
    }

    public JFrame getFrame() {
        return frame;
    }

    public static Banzai get() {
        return banzai;
    }

    public static void main(String[] args) throws Exception {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            log.info(e.getMessage(), e);
        }
        banzai = new Banzai(args);
        if (!System.getProperties().containsKey("openfix")) {
            banzai.logon();
        }
        shutdownLatch.await();
    }

}
