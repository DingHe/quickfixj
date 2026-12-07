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

import quickfix.Application;
import quickfix.DefaultMessageFactory;
import quickfix.DoNotSend;
import quickfix.FieldNotFound;
import quickfix.FixVersions;
import quickfix.IncorrectDataFormat;
import quickfix.IncorrectTagValue;
import quickfix.Message;
import quickfix.RejectLogon;
import quickfix.Session;
import quickfix.SessionID;
import quickfix.SessionNotFound;
import quickfix.UnsupportedMessageType;
import quickfix.field.AvgPx;
import quickfix.field.BeginString;
import quickfix.field.BusinessRejectReason;
import quickfix.field.ClOrdID;
import quickfix.field.CumQty;
import quickfix.field.CxlType;
import quickfix.field.DeliverToCompID;
import quickfix.field.ExecID;
import quickfix.field.HandlInst;
import quickfix.field.LastPx;
import quickfix.field.LastShares;
import quickfix.field.LeavesQty;
import quickfix.field.LocateReqd;
import quickfix.field.MsgSeqNum;
import quickfix.field.MsgType;
import quickfix.field.OrdStatus;
import quickfix.field.OrdType;
import quickfix.field.OrderQty;
import quickfix.field.OrigClOrdID;
import quickfix.field.Price;
import quickfix.field.RefMsgType;
import quickfix.field.RefSeqNum;
import quickfix.field.SenderCompID;
import quickfix.field.SessionRejectReason;
import quickfix.field.Side;
import quickfix.field.StopPx;
import quickfix.field.Symbol;
import quickfix.field.TargetCompID;
import quickfix.field.Text;
import quickfix.field.TimeInForce;
import quickfix.field.TransactTime;

import javax.swing.*;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Observable;
import java.util.Observer;

// BanzaiApplication 是 QuickFIX/J 官方示例客户端 Banzai 的核心业务处理器与会话桥接类，实现了 quickfix.Application 接口。它在 QuickFIX/J 引擎线程与 Swing 界面/业务领域模型之间承担了以下职责：
// 协议生命周期与消息路由：接收底层 FIX 引擎回调（onCreate、onLogon、onLogout、toAdmin、toApp、fromAdmin、fromApp），并将应用层入站消息（fromApp）通过 SwingUtilities.invokeLater 投递到 Swing 事件派发线程（EDT）处理，避免跨线程直接修改 UI 模型。
// 订单全生命周期管理：封装了新建订单（NewOrderSingle，MsgType=D）、撤单（OrderCancelRequest，MsgType=F）、改单（OrderCancelReplaceRequest，MsgType=G）的构造与发送，并处理回报消息（ExecutionReport，MsgType=8）与拒单回报（OrderCancelReject，MsgType=9），同步更新 OrderTableModel 与 ExecutionTableModel。
// 跨 FIX 版本适配：在下单、撤单、改单与回报解析时兼容 FIX.4.0、FIX.4.1、FIX.4.2、FIX.4.3、FIX.4.4 以及 FIXT.1.1（FIX.5.0 系列会话层）的消息结构与字段差异。
// 领域模型与 FIX 枚举双向映射：通过 TwoWayMap 在 Banzai 业务枚举（OrderSide、OrderType、OrderTIF）与 FIX 字段类型（Side、OrdType、TimeInForce）之间进行双向转换。
// 幂等去重与协议拒收：基于 execIDs 按 SessionID 维护已处理的 ExecID 集合防止重复成交回报；支持发送会话级拒收（Reject，MsgType=3）与业务级拒收（BusinessMessageReject，MsgType=j），并具备用于 OpenFIX 认证测试的开关标志。
// 事件通知：通过 ObservableOrder 与 ObservableLogon 向外部观察者推送订单状态变更与会话登录/登出事件。

public class BanzaiApplication implements Application {
    // QuickFIX/J 默认消息工厂，用于按 BeginString（如 FIX.4.2、FIX.4.4）与 MsgType 动态构造拒收回复消息（sendSessionReject、sendBusinessReject）。
    private final DefaultMessageFactory messageFactory = new DefaultMessageFactory();
    // 订单表格数据模型
    private OrderTableModel orderTableModel = null;
    // 成交明细表格数据模型
    private ExecutionTableModel executionTableModel = null;
    // 订单状态被观察者实例，当订单状态或关键字段更新后调用 update(order) 通知已注册的 Observer。
    private final ObservableOrder observableOrder = new ObservableOrder();
    // 会话登录状态被观察者实例，在 onLogon 和 onLogout 时分别调用 logon(sessionID) 和 logoff(sessionID) 通知观察者。
    private final ObservableLogon observableLogon = new ObservableLogon();
    // 应用可用性标志。为 false 时，MessageProcessor.run() 收到应用消息会直接回复 BusinessRejectReason.APPLICATION_NOT_AVAILABLE（业务不可用）。
    private boolean isAvailable = true;
    // OpenFIX 认证测试标志。为 true 时，MessageProcessor.run() 会回复 BusinessRejectReason.CONDITIONALLY_REQUIRED_FIELD_MISSING（条件必填字段缺失）。
    private boolean isMissingField;
    // 买卖方向双向映射表，关联业务侧 OrderSide（如 BUY、SELL、SHORT_SELL 等）与 FIX Side 字段对象，在 static 代码块中初始化。
    static private final TwoWayMap sideMap = new TwoWayMap();
    // 订单类型双向映射表，关联业务侧 OrderType（MARKET、LIMIT、STOP、STOP_LIMIT）与 FIX OrdType 字段对象，在 static 代码块中初始化。
    static private final TwoWayMap typeMap = new TwoWayMap();
    // 订单有效期（TimeInForce）双向映射表，关联业务侧 OrderTIF（DAY、IOC、OPG、GTC、GTX）与 FIX TimeInForce 字段对象，在 static 代码块中初始化。
    static private final TwoWayMap tifMap = new TwoWayMap();
    // 按 SessionID 分组记录已处理成交回报编号（ExecID）的集合，供 alreadyProcessed 实现成交回报幂等过滤。
    static private final HashMap<SessionID, HashSet<ExecID>> execIDs = new HashMap<>();
    // 构造方法，接收并保存订单表模型与成交表模型引用，供后续订单生命周期维护与界面表格刷新使用。
    public BanzaiApplication(OrderTableModel orderTableModel,
            ExecutionTableModel executionTableModel) {
        this.orderTableModel = orderTableModel;
        this.executionTableModel = executionTableModel;
    }
    // 在 QuickFIX/J 为指定 SessionID 创建会话实例时触发。
    // 当前为空实现，可用于会话初始化或状态准备。
    public void onCreate(SessionID sessionID) {
    }
    // 在 FIX 会话成功完成 Logon 握手并建立连接时触发；
    // 调用 observableLogon.logon(sessionID) 广播登录事件。
    public void onLogon(SessionID sessionID) {
        observableLogon.logon(sessionID);
    }
    // 在 FIX 会话断开或完成 Logout 时触发；
    // 调用 observableLogon.logoff(sessionID) 广播登出事件。
    public void onLogout(SessionID sessionID) {
        observableLogon.logoff(sessionID);
    }

    // 在 QuickFIX/J 即将向对端发送会话/管理层消息（如 Logon、Logout、Heartbeat、TestRequest、ResendRequest、Reject）前调用。
    // 当前为空实现，可用于在发出的管理消息上附加认证字段或自定义头信息。
    public void toAdmin(quickfix.Message message, SessionID sessionID) {
    }
    // 在 QuickFIX/J 即将向对端发送应用层消息（如 NewOrderSingle、OrderCancelRequest、OrderCancelReplaceRequest）前调用。
    // 当前为空实现；若抛出 DoNotSend 异常，引擎将取消发送该消息。
    public void toApp(quickfix.Message message, SessionID sessionID) throws DoNotSend {
    }
    // 在 QuickFIX/J 接收到对端发来的会话/管理层消息时调用。
    // 当前为空实现；若校验失败可抛出 RejectLogon 等异常拒绝登录或触发会话级异常。
    public void fromAdmin(quickfix.Message message, SessionID sessionID) throws FieldNotFound,
            IncorrectDataFormat, IncorrectTagValue, RejectLogon {
    }
    // 在 QuickFIX/J 接收到对端发来的应用层消息时调用。
    // 不直接解析业务，而是创建 MessageProcessor(message, sessionID) 并通过 SwingUtilities.invokeLater(...) 异步调度到 Swing EDT 执行，捕获并吞掉调度异常。
    public void fromApp(quickfix.Message message, SessionID sessionID) throws FieldNotFound,
            IncorrectDataFormat, IncorrectTagValue, UnsupportedMessageType {
        try {
            SwingUtilities.invokeLater(new MessageProcessor(message, sessionID));
        } catch (Exception e) {
        }
    }

    public class MessageProcessor implements Runnable {
        private final quickfix.Message message;
        private final SessionID sessionID;
        // MessageProcessor 的构造方法，保存待处理的应用层 quickfix.Message 与来源 SessionID。
        public MessageProcessor(quickfix.Message message, SessionID sessionID) {
            this.message = message;
            this.sessionID = sessionID;
        }

        public void run() {
            try {
                MsgType msgType = new MsgType();
                if (isAvailable) {
                    if (isMissingField) {
                        // 若 isAvailable 为 true 且 isMissingField 为 true，调用 sendBusinessReject 返回 CONDITIONALLY_REQUIRED_FIELD_MISSING（用于 OpenFIX 认证测试）。
                        // For OpenFIX certification testing
                        sendBusinessReject(message, BusinessRejectReason.CONDITIONALLY_REQUIRED_FIELD_MISSING, "Conditionally required field missing");
                    }
                    // 若消息头设置了 DeliverToCompID（Tag 128），调用 sendSessionReject 返回 COMPID_PROBLEM（用于 OpenFIX 认证测试）。
                    else if (message.getHeader().isSetField(DeliverToCompID.FIELD)) {
                        // This is here to support OpenFIX certification
                        sendSessionReject(message, SessionRejectReason.COMPID_PROBLEM);
                    // 读取消息头 MsgType（Tag 35）：若为 "8"（ExecutionReport），调用 executionReport(message, sessionID)
                    } else if (message.getHeader().getField(msgType).valueEquals("8")) {
                        executionReport(message, sessionID);
                    // 若为 "9"（OrderCancelReject），调用 cancelReject(message, sessionID)；
                    } else if (message.getHeader().getField(msgType).valueEquals("9")) {
                        cancelReject(message, sessionID);
                    } else {
                    // 其他消息类型则调用 sendBusinessReject 返回 UNSUPPORTED_MESSAGE_TYPE。
                        sendBusinessReject(message, BusinessRejectReason.UNSUPPORTED_MESSAGE_TYPE,
                                "Unsupported Message Type");
                    }
                } else {
                    // 若 isAvailable 为 false，调用 sendBusinessReject 返回 APPLICATION_NOT_AVAILABLE。
                    sendBusinessReject(message, BusinessRejectReason.APPLICATION_NOT_AVAILABLE,
                            "Application not available");
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }
    // 用于在应用层检测到 FIX 会话级问题时
    // 构造并发送标准 FIX 会话层拒收消息（Reject，MsgType = "3"）。
    // Message message（参数 1）：触发会话级拒收的原始入站 FIX 消息。方法从其消息头读取协议版本（BeginString）、路由标识（SenderCompID、TargetCompID）、入站消息序号（MsgSeqNum）以及被拒消息类型（MsgType）。
    // int rejectReason（参数 2）：会话拒收原因代码（对应 FIX 字段 SessionRejectReason，Tag 373），例如 SessionRejectReason.COMPID_PROBLEM（例如 9）。
    private void sendSessionReject(Message message, int rejectReason) throws FieldNotFound,
            SessionNotFound {
        // 依据原消息头的 BeginString（Tag 8）创建对应 FIX 版本的 Reject 消息实例并赋值给 reply。
        Message reply = createMessage(message, MsgType.REJECT);
        // 反转消息头路由
        // 将原消息头的 TargetCompID（Tag 56）写入 reply 头部的 SenderCompID（Tag 49），将原消息头的 SenderCompID（Tag 49）写入 reply 头部的 TargetCompID（Tag 56），确保拒收消息发回原发送端。
        reverseRoute(message, reply);
        // 提取被拒消息的序号：从原消息的 Header 中读取 MsgSeqNum（Tag 34，入站消息序列号）的字符串值，存入局部变量 refSeqNum，用于指明被拒收的是哪一条消息。
        String refSeqNum = message.getHeader().getString(MsgSeqNum.FIELD);
        reply.setString(RefSeqNum.FIELD, refSeqNum);
        // 回填被拒消息类型：从原消息的 Header 读取 MsgType（Tag 35，如 "8" 或 "D"）
        // 写入回复消息的 RefMsgType（Tag 372），标明被拒消息的原始 MsgType。
        reply.setString(RefMsgType.FIELD, message.getHeader().getString(MsgType.FIELD));
        // 设置会话拒收原因码
        reply.setInt(SessionRejectReason.FIELD, rejectReason);
        // 通过会话发送拒收消息
        Session.sendToTarget(reply);
    }
    // 用于在应用层处理入站 FIX 消息时遇到业务层不可用、不支持的消息类型或条件必填字段缺失等情况时
    // 构造并发送标准 FIX 业务层拒收消息（BusinessMessageReject，MsgType = "j"）
    // Message message（参数 1）：触发业务层拒收的原始入站 FIX 消息。方法通过读取它的消息头获取协议版本（BeginString）、路由标识（SenderCompID、TargetCompID）、入站序列号（MsgSeqNum）及原消息类型（MsgType）。
    private void sendBusinessReject(Message message, int rejectReason, String rejectText)
            throws FieldNotFound, SessionNotFound {
        Message reply = createMessage(message, MsgType.BUSINESS_MESSAGE_REJECT);
        reverseRoute(message, reply);
        String refSeqNum = message.getHeader().getString(MsgSeqNum.FIELD);
        reply.setString(RefSeqNum.FIELD, refSeqNum);
        reply.setString(RefMsgType.FIELD, message.getHeader().getString(MsgType.FIELD));
        reply.setInt(BusinessRejectReason.FIELD, rejectReason);
        reply.setString(Text.FIELD, rejectText);
        Session.sendToTarget(reply);
    }
    // 用于在发送会话级拒收（MsgType.REJECT）或业务级拒收（MsgType.BUSINESS_MESSAGE_REJECT）时，根据入站消息使用的 FIX 协议版本快速构造对应类型的空白回复消息对象。
    private Message createMessage(Message message, String msgType) throws FieldNotFound {
        // 返回 quickfix.Message 实例，代表刚构造出的未填充业务体字段的 FIX 消息对象
        return messageFactory.create(message.getHeader().getString(BeginString.FIELD), msgType);
    }
    // 用于在构造拒收回复消息（如 sendSessionReject 或 sendBusinessReject）时，反转 FIX 消息头中的发送方与接收方标识，使回复能够沿原路径正确路由回对端。
    // Message message（参数 1）：触发回复的原始入站 FIX 消息。方法从它的消息头中读取入站时的 TargetCompID（Tag 56）和 SenderCompID（Tag 49）。
    // Message reply（参数 2）：待发送的回复 FIX 消息对象（通常由 createMessage 刚创建），其消息头将被写入反转后的 SenderCompID 与 TargetCompID。
    private void reverseRoute(Message message, Message reply) throws FieldNotFound {
        // 从入站消息 message 的标准消息头中提取 TargetCompID（Tag 56），即入站消息指定的接收方 CompID（也就是本端作为接收方时的标识）。
        reply.getHeader().setString(SenderCompID.FIELD,
                message.getHeader().getString(TargetCompID.FIELD));
        // 将该值写入回复消息 reply 的标准消息头 SenderCompID（Tag 49），表明这条回复是由本端发出的。
        reply.getHeader().setString(TargetCompID.FIELD,
                message.getHeader().getString(SenderCompID.FIELD));
    }
    // 负责处理对端发来的 FIX 执行回报消息（ExecutionReport，MsgType = "8"）。
    // 在 Swing EDT 中执行，完成成交回报幂等去重、本次成交数量计算、订单状态与累计成交指标更新、表格模型同步、观察者通知以及成交明细记录追加。
    // Message message（参数 1）：入站 FIX ExecutionReport 消息对象，包含 ExecID、ClOrdID、OrdStatus、成交数量/价格、订单状态变更字段及可选附言 Text 等。
    // SessionID sessionID（参数 2）：该执行回报所属的 FIX 会话标识，用于按会话维度进行 ExecID 幂等去重，并在生成 Execution 记录时拼接唯一 exchangeID。
    private void executionReport(Message message, SessionID sessionID) throws FieldNotFound {
        // 从消息中提取成交回报唯一编号 ExecID（Tag 17）并强转为 ExecID 类型。
        ExecID execID = (ExecID) message.getField(new ExecID());
        if (alreadyProcessed(execID, sessionID))
            return;
        // 提取客户端订单号 ClOrdID（Tag 11）的值，从 orderTableModel 中查找对应的本地 Order 对象。
        Order order = orderTableModel.getOrder(message.getField(new ClOrdID()).getValue());
        if (order == null) {
            return;
        }

        BigDecimal fillSize;
        // 检查消息中是否设置了 LastShares（Tag 32，本次成交数量，常见于早期 FIX 版本）
        if (message.isSetField(LastShares.FIELD)) {
            LastShares lastShares = new LastShares();
            message.getField(lastShares);
            // 通过字符串拼接转 BigDecimal，避免浮点二进制表示误差。
            fillSize = new BigDecimal("" + lastShares.getValue());
        } else {
            // > FIX 4.1
            // 未设置 LastShares 时（如较新 FIX 版本使用 LeavesQty），读取 LeavesQty（Tag 151，剩余未成交数量）
            LeavesQty leavesQty = new LeavesQty();
            message.getField(leavesQty);
            // 计算本次成交量
            fillSize = new BigDecimal(order.getQuantity()).subtract(new BigDecimal("" + leavesQty.getValue()));
        }
        // 判断本次成交量 fillSize 是否大于 0。
        if (fillSize.compareTo(BigDecimal.ZERO) > 0) {
            // 从订单当前未成交量 order.getOpen() 中扣减本次成交数量。
            order.setOpen(order.getOpen() - (int) Double.parseDouble(fillSize.toPlainString()));
            // 读取 CumQty（Tag 14，累计已成交数量）并更新 order.executed
            order.setExecuted(Double.parseDouble(message.getString(CumQty.FIELD)));
            // 读取 AvgPx（Tag 6，成交均价）并更新 order.avgPx。
            order.setAvgPx(Double.parseDouble(message.getString(AvgPx.FIELD)));
        }
        // 根据 OrdStatus 更新订单状态与改单字段
        OrdStatus ordStatus = (OrdStatus) message.getField(new OrdStatus());
        // 若订单状态为 REJECTED（已拒收），将 order.rejected 设为 true，并将未成交数量 open 置为 0。
        if (ordStatus.valueEquals(OrdStatus.REJECTED)) {
            order.setRejected(true);
            order.setOpen(0);
        // 若订单状态为 CANCELED（已撤单）或 DONE_FOR_DAY（当日完成/失效），将 order.canceled 设为 true，并将未成交数量 open 置为 0。
        } else if (ordStatus.valueEquals(OrdStatus.CANCELED)
                || ordStatus.valueEquals(OrdStatus.DONE_FOR_DAY)) {
            order.setCanceled(true);
            order.setOpen(0);
        // 若订单状态为 NEW（新订单已确认）且本地订单仍处于 isNew() == true 状态，则将 order.new 置为 false，表示已完成新单确认流转。
        } else if (ordStatus.valueEquals(OrdStatus.NEW)) {
            if (order.isNew()) {
                order.setNew(false);
            }
        // 若订单状态为 REPLACED（改单成功生效）：
        } else if (ordStatus.valueEquals(OrdStatus.REPLACED)) {
            OrderQty orderQty = new OrderQty();
            message.getField(orderQty);
            order.setQuantity((int)orderQty.getValue());

            LeavesQty leavesQty = new LeavesQty();
            message.getField(leavesQty);
            order.setOpen((int)leavesQty.getValue());

            CumQty cumQty = new CumQty();
            message.getField(cumQty);
            order.setExecuted((int)cumQty.getValue());

            if (message.isSetField(Price.FIELD)){
                Price price = new Price();
                message.getField(price);
                order.setLimit(price.getValue());
            }
            if (message.isSetField(StopPx.FIELD)){
                StopPx stopPx = new StopPx();
                message.getField(stopPx);
                order.setStop(stopPx.getValue());
            }
        }
        // 尝试读取可选字段 Text（Tag 58，文本说明/原因）并写入 order.message；若消息中不包含 Text，捕获 FieldNotFound 并忽略。
        try {
            order.setMessage(message.getField(new Text()).getValue());
        } catch (FieldNotFound e) {
        }
        // 根据消息中的 ClOrdID（Tag 11）通知订单表格模型刷新该订单行。
        orderTableModel.updateOrder(order, message.getField(new ClOrdID()).getValue());
        // 通过观察者模式通知已注册的订单观察者订单已更新。
        observableOrder.update(order);
        // 仅当本次有实际成交数量时才生成成交记录。
        if (fillSize.compareTo(BigDecimal.ZERO) > 0) {
            Execution execution = new Execution();
            execution.setExchangeID(sessionID + message.getField(new ExecID()).getValue());

            execution.setSymbol(message.getField(new Symbol()).getValue());
            execution.setQuantity(fillSize.intValue());
            if (message.isSetField(LastPx.FIELD)) {
                execution.setPrice(Double.parseDouble(message.getString(LastPx.FIELD)));
            }
            Side side = (Side) message.getField(new Side());
            execution.setSide(FIXSideToSide(side));
            // 将成交记录添加到 executionTableModel 中刷新成交明细表。
            executionTableModel.addExecution(execution);
        }
    }
    // 用于在 Swing 事件派发线程中处理对端返回的 FIX 撤单或改单拒收消息
    // 将拒收附言写回对应订单并刷新 orderTableModel 中的订单状态展示。
    // Message message（参数 1）：入站 FIX OrderCancelReject 消息对象，包含被拒撤单/改单请求的 ClOrdID、原订单的 OrigClOrdID，以及可选的拒收原因文本 Text。
    // SessionID sessionID（参数 2）：该拒收消息所属的 FIX 会话标识；方法签名保留了该参数以与 executionReport 等消息处理方法保持一致，当前方法体内部未直接使用该参数。
    private void cancelReject(Message message, SessionID sessionID) throws FieldNotFound {
        // 提取本次撤单/改单请求的 ClOrdID：从入站 message 中读取 ClOrdID（Tag 11）字段并取出字符串值存入 id。
        String id = message.getField(new ClOrdID()).getValue();
        // 按请求 ID 查询订单对象
        Order order = orderTableModel.getOrder(id);
        if (order == null)
            return;
        // 回溯定位原始订单
        if (order.getOriginalID() != null)
            order = orderTableModel.getOrder(order.getOriginalID());
        // 写入可选的拒收文本说明
        try {
            order.setMessage(message.getField(new Text()).getValue());
        } catch (FieldNotFound e) {
        }
        // 按 OrigClOrdID 刷新订单表模型
        orderTableModel.updateOrder(order, message.getField(new OrigClOrdID()).getValue());
    }
    // 用于在 executionReport 处理 ExecutionReport（MsgType = "8"）时，判断当前 FIX 会话（sessionID）下是否已经接收并处理过指定的成交回报编号（execID），从而实现成交回报的幂等过滤。
    // 返回 true 表示该 execID 在当前 sessionID 下已经被处理过（属于重复回报，调用方应跳过后续处理）；返回 false 表示首次见到该 execID，方法已将其记录到缓存中，调用方可以继续处理。
    private boolean alreadyProcessed(ExecID execID, SessionID sessionID) {
        HashSet<ExecID> set = execIDs.get(sessionID);
        if (set == null) {
            set = new HashSet<>();
            set.add(execID);
            execIDs.put(sessionID, set);
            return false;
        } else {
            if (set.contains(execID))
                return true;
            set.add(execID);
            return false;
        }
    }
    // 用于将组装好的出站 FIX 应用层消息（如 NewOrderSingle、OrderCancelRequest、OrderCancelReplaceRequest）发送到指定的 FIX 会话（SessionID），
    // 并对找不到目标会话的情况做基础异常捕获与输出。
    private void send(quickfix.Message message, SessionID sessionID) {
        try {
            Session.sendToTarget(message, sessionID);
        } catch (SessionNotFound e) {
            System.out.println(e);
        }
    }
    // 负责根据订单所属 FIX 会话的协议版本（BeginString），将 Order 对象分发给对应协议版本的 NewOrderSingle（MsgType = "D"）构造与发送方法。
    // Order order（参数 1）：待发送的本地订单实体对象，包含目标会话 sessionID（进而携带协议版本 BeginString）、ID、symbol、quantity、side、type、tif、limit、stop 等下单所需信息。
    public void send(Order order) {
        // 提取订单关联会话的 FIX 协议版本：
        String beginString = order.getSessionID().getBeginString();
        // 按协议版本字符串进行分支匹配
        switch (beginString) {
            case FixVersions.BEGINSTRING_FIX40:
                send40(order);
                break;
            case FixVersions.BEGINSTRING_FIX41:
                send41(order);
                break;
            case FixVersions.BEGINSTRING_FIX42:
                send42(order);
                break;
            case FixVersions.BEGINSTRING_FIX43:
                send43(order);
                break;
            case FixVersions.BEGINSTRING_FIX44:
                send44(order);
                break;
            case FixVersions.BEGINSTRING_FIXT11:
                send50(order);
                break;
        }
    }

    public void send40(Order order) {
        quickfix.fix40.NewOrderSingle newOrderSingle = new quickfix.fix40.NewOrderSingle(
                new ClOrdID(order.getID()), new HandlInst('1'), new Symbol(order.getSymbol()),
                sideToFIXSide(order.getSide()), new OrderQty(order.getQuantity()),
                typeToFIXType(order.getType()));

        send(populateOrder(order, newOrderSingle), order.getSessionID());
    }

    public void send41(Order order) {
        quickfix.fix41.NewOrderSingle newOrderSingle = new quickfix.fix41.NewOrderSingle(
                new ClOrdID(order.getID()), new HandlInst('1'), new Symbol(order.getSymbol()),
                sideToFIXSide(order.getSide()), typeToFIXType(order.getType()));
        newOrderSingle.set(new OrderQty(order.getQuantity()));

        send(populateOrder(order, newOrderSingle), order.getSessionID());
    }

    public void send42(Order order) {
        quickfix.fix42.NewOrderSingle newOrderSingle = new quickfix.fix42.NewOrderSingle(
                new ClOrdID(order.getID()), new HandlInst('1'), new Symbol(order.getSymbol()),
                sideToFIXSide(order.getSide()), new TransactTime(), typeToFIXType(order.getType()));
        newOrderSingle.set(new OrderQty(order.getQuantity()));

        send(populateOrder(order, newOrderSingle), order.getSessionID());
    }

    public void send43(Order order) {
        quickfix.fix43.NewOrderSingle newOrderSingle = new quickfix.fix43.NewOrderSingle(
                new ClOrdID(order.getID()), new HandlInst('1'), sideToFIXSide(order.getSide()),
                new TransactTime(), typeToFIXType(order.getType()));
        newOrderSingle.set(new OrderQty(order.getQuantity()));
        newOrderSingle.set(new Symbol(order.getSymbol()));
        send(populateOrder(order, newOrderSingle), order.getSessionID());
    }
    // 用于在会话协议版本为 FIX.4.4 时（由 send(Order) 分发调用），将领域模型 Order 转换为 FIX.4.4 的 NewOrderSingle（MsgType = "D"）消息，补充通用条件字段后发送到目标 FIX 会话
    // Order order（参数 1）：本地订单实体对象，提供客户端订单编号（order.getID()）、买卖方向（order.getSide()）、订单类型（order.getType()）、委托数量（order.getQuantity()）、证券代码（order.getSymbol()）、目标会话（order.getSessionID()）以及限价/止损价/有效期（TIF）等字段。
    public void send44(Order order) {
        quickfix.fix44.NewOrderSingle newOrderSingle = new quickfix.fix44.NewOrderSingle(
               // 用订单当前的 ID 构造客户端订单号字段（ClOrdID，Tag 11）。
                new ClOrdID(order.getID()),
                // 将业务枚举 OrderSide 映射为 FIX Side 字段（Tag 54）。
                sideToFIXSide(order.getSide()),
                // 创建当前时间戳的 TransactTime 字段对象（Tag 60，交易发生/发起时间）。
                new TransactTime(),
                // 将业务枚举 OrderType 映射为 FIX OrdType 字段（Tag 40）。
                typeToFIXType(order.getType()));
        // 设置委托数量字段
        newOrderSingle.set(new OrderQty(order.getQuantity()));
        // 设置标的合约代码字段
        newOrderSingle.set(new Symbol(order.getSymbol()));
        newOrderSingle.set(new HandlInst('1'));
        // 补充条件字段并发送消息：
        send(populateOrder(order, newOrderSingle), order.getSessionID());
    }

    public void send50(Order order) {
        quickfix.fix50.NewOrderSingle newOrderSingle = new quickfix.fix50.NewOrderSingle(
                new ClOrdID(order.getID()), sideToFIXSide(order.getSide()),
                new TransactTime(), typeToFIXType(order.getType()));
        newOrderSingle.set(new OrderQty(order.getQuantity()));
        newOrderSingle.set(new Symbol(order.getSymbol()));
        newOrderSingle.set(new HandlInst('1'));
        send(populateOrder(order, newOrderSingle), order.getSessionID());
    }
    // 用于在 send40～send50 构造出各版本 NewOrderSingle（MsgType = "D"）基础字段之后，
    // 根据订单类型（OrderType）、买卖方向（OrderSide）和有效期（OrderTIF）补充相应的条件字段与通用字段。
    public quickfix.Message populateOrder(Order order, quickfix.Message newOrderSingle) {
        // 读取当前订单的 OrderType
        OrderType type = order.getType();
        // 当 type 为 OrderType.LIMIT 时，读取 order.getLimit() 构造 Price（Tag 44，委托限价）并通过 newOrderSingle.setField(...) 写入消息。
        if (type == OrderType.LIMIT)
            newOrderSingle.setField(new Price(order.getLimit()));
        else if (type == OrderType.STOP) {
            newOrderSingle.setField(new StopPx(order.getStop()));
        } else if (type == OrderType.STOP_LIMIT) {
            newOrderSingle.setField(new Price(order.getLimit()));
            newOrderSingle.setField(new StopPx(order.getStop()));
        }

        if (order.getSide() == OrderSide.SHORT_SELL
                || order.getSide() == OrderSide.SHORT_SELL_EXEMPT) {
            newOrderSingle.setField(new LocateReqd(false));
        }

        newOrderSingle.setField(tifToFIXTif(order.getTIF()));
        return newOrderSingle;
    }

    public void cancel(Order order) {
        String beginString = order.getSessionID().getBeginString();
        switch (beginString) {
            case "FIX.4.0":
                cancel40(order);
                break;
            case "FIX.4.1":
                cancel41(order);
                break;
            case "FIX.4.2":
                cancel42(order);
                break;
        }
    }

    public void cancel40(Order order) {
        String id = order.generateID();
        quickfix.fix40.OrderCancelRequest message = new quickfix.fix40.OrderCancelRequest(
                new OrigClOrdID(order.getID()), new ClOrdID(id), new CxlType(CxlType.FULL_REMAINING_QUANTITY), new Symbol(order
                        .getSymbol()), sideToFIXSide(order.getSide()), new OrderQty(order
                        .getQuantity()));

        orderTableModel.addID(order, id);
        send(message, order.getSessionID());
    }

    public void cancel41(Order order) {
        String id = order.generateID();
        quickfix.fix41.OrderCancelRequest message = new quickfix.fix41.OrderCancelRequest(
                new OrigClOrdID(order.getID()), new ClOrdID(id), new Symbol(order.getSymbol()),
                sideToFIXSide(order.getSide()));
        message.setField(new OrderQty(order.getQuantity()));

        orderTableModel.addID(order, id);
        send(message, order.getSessionID());
    }

    public void cancel42(Order order) {
        String id = order.generateID();
        quickfix.fix42.OrderCancelRequest message = new quickfix.fix42.OrderCancelRequest(
                new OrigClOrdID(order.getID()), new ClOrdID(id), new Symbol(order.getSymbol()),
                sideToFIXSide(order.getSide()), new TransactTime());
        message.setField(new OrderQty(order.getQuantity()));

        orderTableModel.addID(order, id);
        send(message, order.getSessionID());
    }

    public void replace(Order order, Order newOrder) {
        String beginString = order.getSessionID().getBeginString();
        switch (beginString) {
            case "FIX.4.0":
                replace40(order, newOrder);
                break;
            case "FIX.4.1":
                replace41(order, newOrder);
                break;
            case "FIX.4.2":
                replace42(order, newOrder);
                break;
        }
    }

    public void replace40(Order order, Order newOrder) {
        quickfix.fix40.OrderCancelReplaceRequest message = new quickfix.fix40.OrderCancelReplaceRequest(
                new OrigClOrdID(order.getID()), new ClOrdID(newOrder.getID()), new HandlInst('1'),
                new Symbol(order.getSymbol()), sideToFIXSide(order.getSide()), new OrderQty(
                        newOrder.getQuantity()), typeToFIXType(order.getType()));

        orderTableModel.addID(order, newOrder.getID());
        send(populateCancelReplace(order, newOrder, message), order.getSessionID());
    }

    public void replace41(Order order, Order newOrder) {
        quickfix.fix41.OrderCancelReplaceRequest message = new quickfix.fix41.OrderCancelReplaceRequest(
                new OrigClOrdID(order.getID()), new ClOrdID(newOrder.getID()), new HandlInst('1'),
                new Symbol(order.getSymbol()), sideToFIXSide(order.getSide()), typeToFIXType(order
                        .getType()));

        orderTableModel.addID(order, newOrder.getID());
        send(populateCancelReplace(order, newOrder, message), order.getSessionID());
    }

    public void replace42(Order order, Order newOrder) {
        quickfix.fix42.OrderCancelReplaceRequest message = new quickfix.fix42.OrderCancelReplaceRequest(
                new OrigClOrdID(order.getID()), new ClOrdID(newOrder.getID()), new HandlInst('1'),
                new Symbol(order.getSymbol()), sideToFIXSide(order.getSide()), new TransactTime(),
                typeToFIXType(order.getType()));

        orderTableModel.addID(order, newOrder.getID());
        send(populateCancelReplace(order, newOrder, message), order.getSessionID());
    }

    Message populateCancelReplace(Order order, Order newOrder, quickfix.Message message) {

        if (order.getQuantity() != newOrder.getQuantity())
            message.setField(new OrderQty(newOrder.getQuantity()));
        if (!order.getLimit().equals(newOrder.getLimit()))
            message.setField(new Price(newOrder.getLimit()));
        return message;
    }

    public Side sideToFIXSide(OrderSide side) {
        return (Side) sideMap.getFirst(side);
    }

    public OrderSide FIXSideToSide(Side side) {
        return (OrderSide) sideMap.getSecond(side);
    }

    public OrdType typeToFIXType(OrderType type) {
        return (OrdType) typeMap.getFirst(type);
    }

    public OrderType FIXTypeToType(OrdType type) {
        return (OrderType) typeMap.getSecond(type);
    }

    public TimeInForce tifToFIXTif(OrderTIF tif) {
        return (TimeInForce) tifMap.getFirst(tif);
    }

    public OrderTIF FIXTifToTif(TimeInForce tif) {
        return (OrderTIF) typeMap.getSecond(tif);
    }

    public void addLogonObserver(Observer observer) {
        observableLogon.addObserver(observer);
    }

    public void deleteLogonObserver(Observer observer) {
        observableLogon.deleteObserver(observer);
    }

    public void addOrderObserver(Observer observer) {
        observableOrder.addObserver(observer);
    }

    public void deleteOrderObserver(Observer observer) {
        observableOrder.deleteObserver(observer);
    }

    private static class ObservableOrder extends Observable {
        public void update(Order order) {
            setChanged();
            notifyObservers(order);
            clearChanged();
        }
    }

    private static class ObservableLogon extends Observable {
        public void logon(SessionID sessionID) {
            setChanged();
            notifyObservers(new LogonEvent(sessionID, true));
            clearChanged();
        }

        public void logoff(SessionID sessionID) {
            setChanged();
            notifyObservers(new LogonEvent(sessionID, false));
            clearChanged();
        }
    }

    static {
        sideMap.put(OrderSide.BUY, new Side(Side.BUY));
        sideMap.put(OrderSide.SELL, new Side(Side.SELL));
        sideMap.put(OrderSide.SHORT_SELL, new Side(Side.SELL_SHORT));
        sideMap.put(OrderSide.SHORT_SELL_EXEMPT, new Side(Side.SELL_SHORT_EXEMPT));
        sideMap.put(OrderSide.CROSS, new Side(Side.CROSS));
        sideMap.put(OrderSide.CROSS_SHORT, new Side(Side.CROSS_SHORT));

        typeMap.put(OrderType.MARKET, new OrdType(OrdType.MARKET));
        typeMap.put(OrderType.LIMIT, new OrdType(OrdType.LIMIT));
        typeMap.put(OrderType.STOP, new OrdType(OrdType.STOP));
        typeMap.put(OrderType.STOP_LIMIT, new OrdType(OrdType.STOP_LIMIT));

        tifMap.put(OrderTIF.DAY, new TimeInForce(TimeInForce.DAY));
        tifMap.put(OrderTIF.IOC, new TimeInForce(TimeInForce.IMMEDIATE_OR_CANCEL));
        tifMap.put(OrderTIF.OPG, new TimeInForce(TimeInForce.AT_THE_OPENING));
        tifMap.put(OrderTIF.GTC, new TimeInForce(TimeInForce.GOOD_TILL_CANCEL));
        tifMap.put(OrderTIF.GTX, new TimeInForce(TimeInForce.GOOD_TILL_CROSSING));
    }

    public boolean isMissingField() {
        return isMissingField;
    }

    public void setMissingField(boolean isMissingField) {
        this.isMissingField = isMissingField;
    }

    public boolean isAvailable() {
        return isAvailable;
    }

    public void setAvailable(boolean isAvailable) {
        this.isAvailable = isAvailable;
    }
}
