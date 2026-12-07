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

import quickfix.SessionID;

// Order 是 QuickFIX/J 官方示例客户端 Banzai 的核心订单领域模型（实体类），实现了 Cloneable 接口。它在整个客户端的交易流程与界面展示中承担以下核心职责：
// 封装订单静态属性与动态状态：记录订单所属的 FIX 会话（SessionID）、标的合约代码（symbol）、下单数量（quantity）、剩余未成交数量（open）、累计已成交数量（executed）、成交均价（avgPx）、买卖方向（side）、订单类型（type）、有效期（tif）、限价（limit）、止损价（stop）以及拒单/撤单/新建/状态附言等状态标志
// 支撑下单、改单与撤单标识流转：通过 generateID() 生成客户端订单号（对应 FIX 中的 ClOrdID），并在 clone() 中将原订单 ID 迁移至 originalID（对应 FIX 改单/撤单中的 OrigClOrdID）同时生成新的 ID，为改单（OrderCancelReplaceRequest）等操作提供新旧订单编号关联。
// 桥接 UI 表单输入与 FIX 协议消息：提供 Double 与 String 重载的价格 setter（setLimit(String)、setStop(String)），方便直接接收 Swing 界面文本框字符串输入并转为数值，随后由 BanzaiApplication 读取并组装成各版本 FIX 消息。
public class Order implements Cloneable {
    // 订单关联的 FIX 会话标识，决定该订单通过哪条 FIX 会话发送及接收回报。
    private SessionID sessionID = null;
    // 交易标的/证券代码（对应 FIX Symbol，Tag 55）。
    private String symbol = null;
    // 订单总委托数量（对应 FIX OrderQty，Tag 38）。
    private int quantity = 0;
    // 当前剩余未成交数量（对应 FIX LeavesQty，Tag 151）；成交扣减或拒单/撤单终结时会相应更新。
    private int open = 0;
    // 累计已成交数量（对应 FIX CumQty，Tag 14）。
    private double executed = 0;
    // 业务侧买卖方向枚举（如买入、卖出、融券卖出等），默认值为买入。
    private OrderSide side = OrderSide.BUY;
    // 业务侧订单类型枚举（如市价单、限价单、止损单、止损限价单），默认值为市价单。
    private OrderType type = OrderType.MARKET;
    // 订单有效期（Time in Force）枚举（如当日有效 DAY、IOC、GTC 等），默认值为 DAY。
    private OrderTIF tif = OrderTIF.DAY;
    // 限价单或止损限价单的委托价格（对应 FIX Price，Tag 44）；使用包装类型 Double 便于用 null 表示未设置限价。
    private Double limit = null;
    // 止损单或止损限价单的触发止损价（对应 FIX StopPx，Tag 99）；使用包装类型 Double 便于用 null 表示未设置止损价。
    private Double stop = null;
    // 累计成交加权平均价格（对应 FIX AvgPx，Tag 6）。
    private double avgPx = 0.0;
    // 订单是否已被拒绝（当收到 OrdStatus.REJECTED 时置为 true）。
    private boolean rejected = false;
    // 订单是否已撤销或当日结束（当收到 OrdStatus.CANCELED 或 OrdStatus.DONE_FOR_DAY 时置为 true）。
    private boolean canceled = false;
    // 标记订单是否仍处于初始新建未确认状态；当收到 OrdStatus.NEW 回报时通常置为 false。
    private boolean isNew = true;
    // 订单状态说明或拒收/回报附言文本（通常来自 FIX Text，Tag 58）。
    private String message = null;
    // 当前订单的客户端订单编号（对应 FIX ClOrdID，Tag 11）。
    private String ID = null;
    // 前序/原始订单编号（对应 FIX OrigClOrdID，Tag 41），在克隆生成改单等新订单时保存原 ID。
    private String originalID = null;
    // 类级别递增计数器，配合系统当前时间戳在 generateID() 中参与构造唯一订单 ID。
    private static int nextID = 1;
    // 调用 generateID() 为新创建的订单自动生成并赋值初始客户端订单号 ID。
    public Order() {
        ID = generateID();
    }

    public Order(String ID) {
        this.ID = ID;
    }

    public Object clone() {
        try {
            Order order = (Order) super.clone();
            order.setOriginalID(getID());
            order.setID(order.generateID());
            return order;
        } catch (CloneNotSupportedException e) {}
        return null;
    }

    public String generateID() {
        return Long.toString(System.currentTimeMillis() + (nextID++));
    }

    public SessionID getSessionID() {
        return sessionID;
    }

    public void setSessionID(SessionID sessionID) {
        this.sessionID = sessionID;
    }

    public String getSymbol() {
        return symbol;
    }

    public void setSymbol(String symbol) {
        this.symbol = symbol;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    public int getOpen() {
        return open;
    }

    public void setOpen(int open) {
        this.open = open;
    }

    public double getExecuted() {
        return executed;
    }

    public void setExecuted(double executed) { this.executed = executed; }

    public OrderSide getSide() {
        return side;
    }

    public void setSide(OrderSide side) {
        this.side = side;
    }

    public OrderType getType() {
        return type;
    }

    public void setType(OrderType type) {
        this.type = type;
    }

    public OrderTIF getTIF() {
        return tif;
    }

    public void setTIF(OrderTIF tif) {
        this.tif = tif;
    }

    public Double getLimit() {
        return limit;
    }

    public void setLimit(Double limit) {
        this.limit = limit;
    }

    public void setLimit(String limit) {
        if (limit == null || limit.equals("")) {
            this.limit = null;
        } else {
            this.limit = Double.parseDouble(limit);
        }
    }

    public Double getStop() {
        return stop;
    }

    public void setStop(Double stop) {
        this.stop = stop;
    }

    public void setStop(String stop) {
        if (stop == null || stop.equals("")) {
            this.stop = null;
        } else {
            this.stop = Double.parseDouble(stop);
        }
    }

    public void setAvgPx(double avgPx) {
        this.avgPx = avgPx;
    }

    public double getAvgPx() {
        return avgPx;
    }

    public void setRejected(boolean rejected) {
        this.rejected = rejected;
    }

    public boolean getRejected() {
        return rejected;
    }

    public void setCanceled(boolean canceled) {
        this.canceled = canceled;
    }

    public boolean getCanceled() {
        return canceled;
    }

    public void setNew(boolean isNew) {
        this.isNew = isNew;
    }

    public boolean isNew() {
        return isNew;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }

    public void setID(String ID) {
        this.ID = ID;
    }

    public String getID() {
        return ID;
    }

    public void setOriginalID(String originalID) {
        this.originalID = originalID;
    }

    public String getOriginalID() {
        return originalID;
    }
}
