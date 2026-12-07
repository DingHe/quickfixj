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

import quickfix.field.ApplVerID;

/**
 * Used by a Session to create a Message.
 *
 * see quickfix.Session
 */
// quickfix.MessageFactory 是 QuickFIX/J 中用于按 FIX 协议版本、消息类型或重复组计数字段动态实例化具体 Message 与 Group 对象的工厂接口，主要供 quickfix.Session（如解析入站报文、构造会话/应用消息或构建重复组时）调用。
//
public interface MessageFactory {

    /**
     * Creates a message for a specified type and FIX version
     *
     * @param beginString the FIX version (for example, "FIX.4.2")
     * @param msgType the FIX message type (for example, "D" for an order)
     * @return a message instance
     */
    // 根据指定的 FIX 协议起始字符串（beginString）和消息类型（msgType），创建一个对应的 Message 实例。
    // beginString（String）：FIX 协议版本标识，例如 "FIX.4.2"、"FIX.4.4" 或 "FIXT.1.1"。
    // msgType（String）：FIX 消息类型（对应标签 35 / MsgType），例如 "D"（单笔订单 NewOrderSingle）、"8"（执行报告 ExecutionReport）。
    Message create(String beginString, String msgType);

    /**
     * Creates a message for a specified type, FIX version, and ApplVerID.
     *
     * @param beginString the FIX version (for example, "FIX.4.2")
     * @param applVerID the ApplVerID (for example "6" for FIX44)
     * @param msgType the FIX message type (for example, "D" for an order)
     * @return a message instance
     */
    // 在 FIXT 1.1 等会话层与业务应用层版本可分离的场景下，结合 beginString、applVerID 和 msgType 创建对应的 Message 实例。
    default Message create(String beginString, ApplVerID applVerID, String msgType) {
        return create(beginString, msgType);
    }

    /**
     * Creates a group for the specified parent message type and
     * for the fields with the corresponding field ID
     *
     * Example: to create a {quickfix.fix42.MarketDataRequest.NoMDEntryTypes}
     * you need to call
     * create({quickfix.field.MsgType#MARKET_DATA_REQUEST}, {quickfix.field.NoMDEntryTypes#FIELD})
     *
     * Function returns null if the group cannot be created.
     *
     * @param beginString the FIX version (for example, "FIX.4.2")
     * @param msgType Message type of the enclosing message
     * @param correspondingFieldID the fieldID of the field in the group
     * @return group, or null if the group can't be created.
     */
    // 根据指定的 FIX 版本、所属外层消息类型以及重复组计数字段 ID，创建一个对应的 Group 实例（用于解析或组装嵌套/平级重复组）。
    Group create(String beginString, String msgType, int correspondingFieldID);
}
