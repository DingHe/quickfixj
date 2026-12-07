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

import org.quickfixj.CharsetSupport;
import org.w3c.dom.CDATASection;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import quickfix.field.ApplExtID;
import quickfix.field.ApplVerID;
import quickfix.field.BeginString;
import quickfix.field.BodyLength;
import quickfix.field.CheckSum;
import quickfix.field.CstmApplVerID;
import quickfix.field.DeliverToCompID;
import quickfix.field.DeliverToLocationID;
import quickfix.field.DeliverToSubID;
import quickfix.field.LastMsgSeqNumProcessed;
import quickfix.field.MessageEncoding;
import quickfix.field.MsgSeqNum;
import quickfix.field.MsgType;
import quickfix.field.NoHops;
import quickfix.field.OnBehalfOfCompID;
import quickfix.field.OnBehalfOfLocationID;
import quickfix.field.OnBehalfOfSendingTime;
import quickfix.field.OnBehalfOfSubID;
import quickfix.field.OrigSendingTime;
import quickfix.field.PossDupFlag;
import quickfix.field.PossResend;
import quickfix.field.SecureDataLen;
import quickfix.field.SenderCompID;
import quickfix.field.SenderLocationID;
import quickfix.field.SenderSubID;
import quickfix.field.SendingTime;
import quickfix.field.SessionRejectReason;
import quickfix.field.Signature;
import quickfix.field.SignatureLength;
import quickfix.field.TargetCompID;
import quickfix.field.TargetLocationID;
import quickfix.field.TargetSubID;
import quickfix.field.XmlData;
import quickfix.field.XmlDataLen;
import quickfix.field.converter.IntConverter;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayOutputStream;
import java.text.DecimalFormat;
import java.util.List;

/**
 * Represents a FIX message.
 */
// quickfix.Message 是 QuickFIX/J 中表示一条完整 FIX 协议消息 的核心类（继承自 FieldMap）
// FIX 协议消息由消息头（Header）、消息体（Body，即当前 Message 自身继承自 FieldMap 的字段与组） 和 消息尾（Trailer） 三部分组成。Message 的主要职责包括：
// 三段式结构封装：通过组合 Header 与 Trailer 实例、自身继承 FieldMap 承载消息体字段与重复组，完整表达 FIX 消息结构。
// 线缆格式序列化与反序列化：将消息组装并计算 BodyLength(9) 与 CheckSum(10) 转为线缆字符串（toString()），保留原始解析文本（toRawString()），并支持按 DataDictionary 和 ValidationSettings 解析（fromString / parse）及校验和验证。
// 会话身份与路由反转：按 SessionID 填充会话头字段（setSessionID），或根据入站消息头生成反向路由头字段（reverseRoute）。
// 诊断与状态判断：提供诊断用 XML 导出（toXML 系列方法）、会话管理消息判定（isAdmin() / isApp()）、克隆（clone()）以及清空/重置（clear() / reset() / isEmpty()）。

public class Message extends FieldMap {

    static final long serialVersionUID = -3193357271891865972L;
    // 存储 FIX 消息头（Header）字段与重复组的容器实例（由 initializeHeader() / newHeader() 初始化）。
    protected Header header;
    // 存储 FIX 消息尾（Trailer）字段与重复组的容器实例，默认按 TRAILER_FIELD_ORDER 排序。
    protected Trailer trailer = new Trailer();
    // 用于在 parse(...) 解析或校验阶段捕获 FieldException 后暂存，供后续验证流程读取与处理。
    private volatile FieldException exception;

    public Message() {
        initializeHeader();
    }
    // 将自定义字段顺序数组 fieldOrder 传给父类 FieldMap(fieldOrder)，并调用 initializeHeader() 初始化消息头。
    protected Message(int[] fieldOrder) {
        super(fieldOrder);
        initializeHeader();
    }
    // 从原始 FIX 字符串 string 构造消息，默认启用校验（validate = true、validateChecksum = true），无数据字典。
    public Message(String string) throws InvalidMessage {
        initializeHeader();
        fromString(string, null, null, true, true);
    }

    public Message(String string, boolean validate) throws InvalidMessage {
        initializeHeader();
        fromString(string, null, null, validate, true);
    }

    public Message(String string, DataDictionary dd) throws InvalidMessage {
        initializeHeader();
        fromString(string, dd, new ValidationSettings(), true, true);
    }

    public Message(String string, DataDictionary dd, ValidationSettings dds) throws InvalidMessage {
        initializeHeader();
        fromString(string, dd, dds, true, true);
    }

    public Message(String string, DataDictionary dd, ValidationSettings dds, boolean validate) throws InvalidMessage {
        initializeHeader();
        fromString(string, dd, dds, validate, true);
    }
    
    public Message(String string, DataDictionary sessionDictionary, DataDictionary applicationDictionary, ValidationSettings validationSettings, boolean validate) throws InvalidMessage {
        initializeHeader();
        fromString(string, sessionDictionary, applicationDictionary, validationSettings, validate, true);
    }

    private void initializeHeader() {
        header = newHeader();
    }

    protected Header newHeader() {
        return new Header();
    }

    public static boolean InitializeXML(String url) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Object clone() {
        try {
            final Message message = getClass().newInstance();
            return cloneTo(message);
        } catch (final InstantiationException | IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    private Object cloneTo(Message message) {
        message.initializeFrom(this);
        message.header.initializeFrom(getHeader());
        message.trailer.initializeFrom(getTrailer());
        return message;
    }

    private static final class Context {
        // 线程复用 StringBuilder 的容量上限阈值，超出时收缩并裁剪。
        private static final int MAX_MESSAGE_BUFFER_SIZE = 4096;
        // 字符集等价场景下复用的 BodyLength 字段对象。
        private final BodyLength bodyLength = new BodyLength(100);
        // 字符集等价场景下复用的 CheckSum 字段对象。
        private final CheckSum checkSum = new CheckSum("000");
        // 线程复用的消息拼接缓冲区。
        private final StringBuilder stringBuilder = new StringBuilder(1024);
    }
    // 线程局部存储，为每个线程维护复用的 Context 实例（含 BodyLength、CheckSum 占位字段和 StringBuilder），
    // 减少 toString() 序列化时的对象分配与锁竞争。
    private static final ThreadLocal<Context> STRING_CONTEXTS = ThreadLocal.withInitial(Context::new);

    /**
     * Do not call this method concurrently while modifying the contents of the message.
     * This is likely to produce unexpected results or will fail with a ConcurrentModificationException
     * since FieldMap.calculateString() is iterating over the TreeMap of fields.
     * 
     * Use toRawString() to get the raw message data.
     * 
     * @return Message as String with calculated body length and checksum.
     */
    // 负责将内存中的 FIX 消息对象（header、消息体 this、trailer）序列化为完整的线缆格式（Wire Format）字符串，
    // 并自动计算与回填 BodyLength（标签 9）和 CheckSum（标签 10）的核心方法。
    @Override
    public String toString() {
        Context context = STRING_CONTEXTS.get();
        if (CharsetSupport.isStringEquivalent()) { // length & checksum can easily be calculated after message is built
            header.setField(context.bodyLength);
            trailer.setField(context.checkSum);
        } else {
            header.setInt(BodyLength.FIELD, bodyLength());
            trailer.setString(CheckSum.FIELD, checksum());
        }
        StringBuilder stringBuilder = context.stringBuilder;
        try {
            header.calculateString(stringBuilder, null, null);
            calculateString(stringBuilder, null, null);
            trailer.calculateString(stringBuilder, null, null);
            if (CharsetSupport.isStringEquivalent()) {
                setBodyLength(stringBuilder);
                setChecksum(stringBuilder);
            }
            return stringBuilder.toString();
        } finally {
            if (stringBuilder.length() > Context.MAX_MESSAGE_BUFFER_SIZE) {
                stringBuilder.setLength(Context.MAX_MESSAGE_BUFFER_SIZE);
                stringBuilder.trimToSize();
            }

            stringBuilder.setLength(0);
        }
    }
    // FIX 协议字段分隔符 SOH（ASCII 0x01，即 '\001'）的字符串常量。
    private static final String SOH = String.valueOf('\001');
    // 定位消息中 BodyLength（标签 9）字段起始位置的搜索前缀（"\0019="）。
    private static final String BODY_LENGTH_FIELD = SOH + String.valueOf(BodyLength.FIELD) + '=';
    // 定位消息中 CheckSum（标签 10）字段起始位置的搜索前缀（"\00110="）。
    private static final String CHECKSUM_FIELD = SOH + String.valueOf(CheckSum.FIELD) + '=';

    private static void setBodyLength(StringBuilder stringBuilder) {
        int bodyLengthIndex = stringBuilder.indexOf(BODY_LENGTH_FIELD, 0);
        int sohIndex = stringBuilder.indexOf(SOH, bodyLengthIndex + 1);
        int checkSumIndex = stringBuilder.lastIndexOf(CHECKSUM_FIELD);
        int length = checkSumIndex - sohIndex;
        bodyLengthIndex += BODY_LENGTH_FIELD.length();
        stringBuilder.replace(bodyLengthIndex, bodyLengthIndex + 3, NumbersCache.get(length));
    }

    private static void setChecksum(StringBuilder stringBuilder) {
        int checkSumIndex = stringBuilder.lastIndexOf(CHECKSUM_FIELD);
        String checkSumValue = NumbersCache.get(MessageUtils.checksum(stringBuilder, 0, checkSumIndex + 1));
        checkSumIndex += CHECKSUM_FIELD.length();
        stringBuilder.replace(checkSumIndex + (3 - checkSumValue.length()), checkSumIndex + 3, checkSumValue);
    }

    /**
     * Return the raw message data as it was passed to the Message class.
     * 
     * This is only available after Message has been parsed via constructor or Message.fromString().
     * Otherwise this method will return NULL.
     * 
     * This method neither does change fields nor calculate body length or checksum.
     * Use toString() for that purpose.
     * 
     * @return Message as String without recalculating body length and checksum.
     */
    public String toRawString() {
        return messageData;
    }

    public int bodyLength() {
        return header.calculateLength() + calculateLength() + trailer.calculateLength();
    }
    // 线程局部的 DecimalFormat("000")，用于在非字符串等价字符集下将校验和格式化为 3 位补零字符串。
    private static final ThreadLocal<DecimalFormat> checksumFormat = ThreadLocal.withInitial(() -> new DecimalFormat("000"));

    private String checksum() {
        return checksumFormat.get().format(
            (header.calculateChecksum() + calculateChecksum() + trailer.calculateChecksum()) & 0xFF);
    }

    public void headerAddGroup(Group group) {
        header.addGroup(group);
    }

    public void headerReplaceGroup(int num, Group group) {
        header.replaceGroup(num, group);
    }

    public Group headerGetGroup(int num, Group group) throws FieldNotFound {
        return header.getGroup(num, group);
    }

    public void headerRemoveGroup(Group group) {
        header.removeGroup(group);
    }

    public boolean headerHasGroup(int field) {
        return header.hasGroup(field);
    }

    public boolean headerHasGroup(int num, int field) {
        return header.hasGroup(num, field);
    }

    public boolean headerHasGroup(int num, Group group) {
        return headerHasGroup(num, group.getFieldTag());
    }

    public boolean headerHasGroup(Group group) {
        return headerHasGroup(group.getFieldTag());
    }

    public void trailerAddGroup(Group group) {
        trailer.addGroup(group);
    }

    public Group trailerGetGroup(int num, Group group) throws FieldNotFound {
        return trailer.getGroup(num, group);
    }

    public void trailerReplaceGroup(int num, Group group) {
        trailer.replaceGroup(num, group);
    }

    public void trailerRemoveGroup(Group group) {
        trailer.removeGroup(group);
    }

    public boolean trailerHasGroup(int field) {
        return trailer.hasGroup(field);
    }

    public boolean trailerHasGroup(int num, int field) {
        return trailer.hasGroup(num, field);
    }

    public boolean trailerHasGroup(int num, Group group) {
        return trailerHasGroup(num, group.getFieldTag());
    }

    public boolean trailerHasGroup(Group group) {
        return trailerHasGroup(group.getFieldTag());
    }

    /**
     * Converts the message into a simple XML format. This format is
     * probably not sufficient for production use, but is more intended
     * for diagnostics and debugging. THIS IS NOT FIXML.
     *
     * To get names instead of tag number, use toXML(DataDictionary)
     * instead.
     *
     * @return an XML representation of the message.
     * @see #toXML(DataDictionary)
     */
    public String toXML() {
        return toXML(false);
    }

    /**
     * Converts the message into a simple XML format. This format is
     * probably not sufficient for production use, but is more intended
     * for diagnostics and debugging. THIS IS NOT FIXML.
     *
     * To get names instead of tag number, use toXML(DataDictionary, boolean)
     * instead.
     *
     * @param indent specifies whether the Transformer may add additional
     *               whitespace when outputting the result tree
     * @return an XML representation of the message.
     * @see #toXML(DataDictionary, boolean)
     */
    public String toXML(boolean indent) {
        return toXML(null, indent);
    }

    /**
     * Converts the message into a simple XML format. This format is
     * probably not sufficient for production use, but is more intended
     * for diagnostics and debugging. THIS IS NOT FIXML.
     *
     * @param dataDictionary
     * @return the XML representation of the message
     */
    public String toXML(DataDictionary dataDictionary) {
        return toXML(dataDictionary, false);
    }

    /**
     * Converts the message into a simple XML format. This format is
     * probably not sufficient for production use, but is more intended
     * for diagnostics and debugging. THIS IS NOT FIXML.
     *
     * @param indent specifies whether the Transformer may add additional
     *               whitespace when outputting the result tree
     * @param dataDictionary
     * @return the XML representation of the message
     */
    public String toXML(DataDictionary dataDictionary, boolean indent) {
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            final Document document = factory.newDocumentBuilder()
                    .newDocument();
            final Element message = document.createElement("message");
            document.appendChild(message);
            toXMLFields(message, "header", header, dataDictionary);
            toXMLFields(message, "body", this, dataDictionary);
            toXMLFields(message, "trailer", trailer, dataDictionary);
            final DOMSource domSource = new DOMSource(document);
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final StreamResult streamResult = new StreamResult(out);
            final TransformerFactory tf = TransformerFactory.newInstance();
            final Transformer serializer = tf.newTransformer();
            serializer.setOutputProperty(OutputKeys.ENCODING, "ISO-8859-1");
            if (indent) {
                serializer.setOutputProperty(OutputKeys.INDENT, "yes");
                serializer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");
            } else {
                serializer.setOutputProperty(OutputKeys.INDENT, "no");
            }
            serializer.transform(domSource, streamResult);
            return out.toString();
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void toXMLFields(Element message, String section, FieldMap fieldMap,
            DataDictionary dataDictionary) {
        final Document document = message.getOwnerDocument();
        final Element fields = document.createElement(section);
        message.appendChild(fields);
        for (final Field<?> field : fieldMap) {
            final Element fieldElement = document.createElement("field");
            if (dataDictionary != null) {
                final String name = dataDictionary.getFieldName(field.getTag());
                if (name != null) {
                    fieldElement.setAttribute("name", name);
                }
                final String enumValue = dataDictionary.getValueName(field.getTag(), field
                        .getObject().toString());
                if (enumValue != null) {
                    fieldElement.setAttribute("enum", enumValue);
                }
            }
            fieldElement.setAttribute("tag", NumbersCache.get(field.getTag()));
            final CDATASection value = document.createCDATASection(field.getObject().toString());
            fieldElement.appendChild(value);
            fields.appendChild(fieldElement);
        }
        for (final int groupKey : fieldMap.groupKeys()) {
            final Element groupsElement = document.createElement("groups");
            fields.appendChild(groupsElement);
            if (dataDictionary != null) {
                final String name = dataDictionary.getFieldName(groupKey);
                if (name != null) {
                    groupsElement.setAttribute("name", name);
                }
            }
            groupsElement.setAttribute("tag", NumbersCache.get(groupKey));
            final List<Group> groups = fieldMap.getGroups(groupKey);
            for (Group group : groups) {
                toXMLFields(groupsElement, "group", group, dataDictionary);
            }
        }
    }

    public Header getHeader() {
        return header;
    }

    public final Trailer getTrailer() {
        return trailer;
    }

    public boolean isAdmin() {
        if (header.isSetField(MsgType.FIELD)) {
            try {
                final String msgType = header.getString(MsgType.FIELD);
                return MessageUtils.isAdminMessage(msgType);
            } catch (final FieldNotFound e) {
                // shouldn't happen
            }
        }
        return false;
    }

    public boolean isApp() {
        return !isAdmin();
    }

    @Override
    public boolean isEmpty() {
        return super.isEmpty() && header.isEmpty() && trailer.isEmpty() && position == 0;
    }

    @Override
    public void clear() {
        super.clear();
        header.clear();
        trailer.clear();
        position = 0;
    }

    @Override
    public void reset() {
        super.reset();
        this.position = 0;
    }
    // 用于表示 FIX 协议消息头（Header） 部分的字段与重复组（Repeating Group）集合
    // 在 FIX 协议报文结构中，消息头位于消息体之前，承载会话标识、报文类型、序列号、发送时间及路由等头字段
    // 如 BeginString(8)、BodyLength(9)、MsgType(35)、SenderCompID(49)、TargetCompID(56)、MsgSeqNum(34)、SendingTime(52) 等）
    // Header 依托 FieldMap 的有序字段与组存储能力，并在序列化拼接时排除 BeginString、BodyLength、MsgType 这三个由外层/固定顺序单独处理的头部字段，避免在通用头字段遍历阶段重复输出。
    public static class Header extends FieldMap {
        static final long serialVersionUID = -3193357271891865972L;
        // 头部序列化排除标签数组
        // 在调用父类 FieldMap.calculateString(...) 拼接消息头字段时，将这三个标签传入前置排除列表，防止被当作普通头部字段重复输出。
        private static final int[] EXCLUDED_HEADER_FIELDS = { BeginString.FIELD, BodyLength.FIELD,
                MsgType.FIELD };

        public Header() {
            super();
        }

        public Header(int[] fieldOrder) {
            super(fieldOrder);
        }

        @Override
        protected void calculateString(StringBuilder buffer, int[] excludedFields, int[] postFields) {
            super.calculateString(buffer, EXCLUDED_HEADER_FIELDS, postFields);
        }
    }
    // Message.Trailer 是 quickfix.Message 中的静态嵌套类，继承自 FieldMap，用于表示 FIX 协议消息尾（Trailer） 部分的字段与重复组（Repeating Group）集合。
    // 在 FIX 协议报文中，消息尾位于消息体之后，承载尾部校验与签名相关字段（典型为 SignatureLength(93)、Signature(89) 以及必须位于报文最末端的 CheckSum(10)）。
    public static class Trailer extends FieldMap {
        static final long serialVersionUID = -3193357271891865972L;
        // 默认的消息尾字段排序数组，规定尾部字段的先后顺序为 SignatureLength.FIELD（标签 93）、Signature.FIELD（标签 89）、CheckSum.FIELD（标签 10）。
        private static final int[] TRAILER_FIELD_ORDER = { SignatureLength.FIELD, Signature.FIELD,
                CheckSum.FIELD };
        // 序列化拼接时的后置字段数组，包含 CheckSum.FIELD（标签 10）。在调用父类 FieldMap.calculateString 时传入该数组，确保校验和字段在其他尾部字段及尾部重复组之后输出，符合 FIX 协议规范。
        private static final int[] TRAILER_POST_FIELDS = { CheckSum.FIELD };

        public Trailer() {
            super(TRAILER_FIELD_ORDER);
        }

        public Trailer(int[] fieldOrder) {
            super(fieldOrder);
        }

        @Override
        protected void calculateString(StringBuilder buffer, int[] excludedFields, int[] postFields) {
            super.calculateString(buffer, null, TRAILER_POST_FIELDS);
        }
    }
    // 用于根据传入的入站消息头（header），将当前消息（this）的 this.header 路由字段反转
    // （例如在构造回复、拒绝或转发响应消息时，把原发送方变为新目标方、原目标方变为新发送方，并互换代发/投递路由字段）。
    public void reverseRoute(Header header) throws FieldNotFound {
        this.header.removeField(BeginString.FIELD);
        this.header.removeField(SenderCompID.FIELD);
        this.header.removeField(SenderSubID.FIELD);
        this.header.removeField(SenderLocationID.FIELD);
        this.header.removeField(TargetCompID.FIELD);
        this.header.removeField(TargetSubID.FIELD);
        this.header.removeField(TargetLocationID.FIELD);

        if (header.isSetField(BeginString.FIELD)) {
            copyField(header, BeginString.FIELD, BeginString.FIELD);

            copyField(header, SenderCompID.FIELD, TargetCompID.FIELD);
            copyField(header, SenderSubID.FIELD, TargetSubID.FIELD);
            copyField(header, SenderLocationID.FIELD, TargetLocationID.FIELD);

            copyField(header, TargetCompID.FIELD, SenderCompID.FIELD);
            copyField(header, TargetSubID.FIELD, SenderSubID.FIELD);
            copyField(header, TargetLocationID.FIELD, SenderLocationID.FIELD);

            this.header.removeField(OnBehalfOfCompID.FIELD);
            this.header.removeField(OnBehalfOfSubID.FIELD);
            this.header.removeField(DeliverToCompID.FIELD);
            this.header.removeField(DeliverToSubID.FIELD);

            copyField(header, OnBehalfOfCompID.FIELD, DeliverToCompID.FIELD);
            copyField(header, OnBehalfOfSubID.FIELD, DeliverToSubID.FIELD);
            copyField(header, DeliverToCompID.FIELD, OnBehalfOfCompID.FIELD);
            copyField(header, DeliverToSubID.FIELD, OnBehalfOfSubID.FIELD);

            this.header.removeField(OnBehalfOfLocationID.FIELD);
            this.header.removeField(DeliverToLocationID.FIELD);

            if (header.getString(BeginString.FIELD).compareTo(FixVersions.BEGINSTRING_FIX41) >= 0) {
                copyField(header, OnBehalfOfLocationID.FIELD, DeliverToLocationID.FIELD);
                copyField(header, DeliverToLocationID.FIELD, OnBehalfOfLocationID.FIELD);
            }
        }
    }

    private void copyField(Header header, int fromField, int toField) throws FieldNotFound {
        if (header.isSetField(fromField)) {
            final String value = header.getString(fromField);
            if (value.length() > 0) {
                this.header.setString(toField, value);
            }
        }
    }

    void setSessionID(SessionID sessionID) {
        header.setString(BeginString.FIELD, sessionID.getBeginString());
        header.setString(SenderCompID.FIELD, sessionID.getSenderCompID());
        optionallySetID(header, SenderSubID.FIELD, sessionID.getSenderSubID());
        optionallySetID(header, SenderLocationID.FIELD, sessionID.getSenderLocationID());
        header.setString(TargetCompID.FIELD, sessionID.getTargetCompID());
        optionallySetID(header, TargetSubID.FIELD, sessionID.getTargetSubID());
        optionallySetID(header, TargetLocationID.FIELD, sessionID.getTargetLocationID());
    }

    private void optionallySetID(Header header, int field, String value) {
        if (!value.equals(SessionID.NOT_SET)) {
            header.setString(field, value);
        }
    }

    public void fromString(String messageData, DataDictionary dd, ValidationSettings validationSettings, boolean doValidation)
            throws InvalidMessage {
        parse(messageData, dd, dd, validationSettings, doValidation, true);
    }

    public void fromString(String messageData, DataDictionary dd, ValidationSettings dds, boolean doValidation,
                           boolean validateChecksum) throws InvalidMessage {
        parse(messageData, dd, dd, dds, doValidation, validateChecksum);
    }

    public void fromString(String messageData, DataDictionary sessionDictionary,
                           DataDictionary applicationDictionary, ValidationSettings validationSettings, boolean doValidation) throws InvalidMessage {
        fromString(messageData, sessionDictionary, applicationDictionary, validationSettings, doValidation, true);
    }

    public void fromString(String messageData, DataDictionary sessionDictionary,
                           DataDictionary applicationDictionary, ValidationSettings validationSettings, boolean doValidation, boolean validateChecksum)
            throws InvalidMessage {
        if (sessionDictionary.isAdminMessage(MessageUtils.getMessageType(messageData))) {
            applicationDictionary = sessionDictionary;
        }
        if (validationSettings == null) {
            validationSettings = new ValidationSettings();
        }
        parse(messageData, sessionDictionary, applicationDictionary, validationSettings, doValidation, validateChecksum);
    }
    // 包级可见核心解析方法，负责按 FIX 协议报文的三段式结构（Header -> Body -> Trailer）协调解析原始报文字符串，并在启用校验时执行 CheckSum(10) 校验和验证，同时统一捕获字段级校验异常（FieldException）暂存到 this.exception 中。
    void parse(String messageData, DataDictionary sessionDataDictionary,
               DataDictionary applicationDataDictionary, ValidationSettings validationSettings, boolean doValidation,
               boolean validateChecksum) throws InvalidMessage {
        this.messageData = messageData;

        try {
            parseHeader(sessionDataDictionary, validationSettings, doValidation);
            parseBody(sessionDataDictionary, applicationDataDictionary, validationSettings, doValidation);
            parseTrailer(sessionDataDictionary);
            if (doValidation && validateChecksum) {
                validateCheckSum(messageData);
            }
        } catch (final FieldException e) {
            exception = e;
        }
    }

    private void validateCheckSum(String messageData) throws InvalidMessage {
        try {
            // Body length is checked at the protocol layer
            final int checksum = trailer.getInt(CheckSum.FIELD);
            if (checksum != MessageUtils.checksum(messageData)) {
                // message will be ignored if checksum is wrong or missing
                throw MessageUtils.newInvalidMessageException("Expected CheckSum=" + MessageUtils.checksum(messageData)
                        + ", Received CheckSum=" + checksum + " in " + messageData, this);
            }
        } catch (final FieldNotFound e) {
            throw MessageUtils.newInvalidMessageException("Field not found: " + e.field + " in " + messageData, this);
        }
    }
    // 负责解析 FIX 协议消息头（Header） 的私有方法
    // 在解析游标当前位置读取消息前导字段（BeginString、BodyLength、MsgType）及后续的头部字段与头内重复组，并在遇到不属于消息头的字段时将其回退，交由后续的 parseBody 处理。
    // dd（DataDictionary）：用于解析消息头的数据字典（通常为会话级字典 sessionDataDictionary），提供头部字段判定、头内重复组（DataDictionary.HEADER_ID）定义以及提取字段时的字典辅助信息；可为 null。
    // dds（ValidationSettings）：消息校验设置对象，在解析头内重复组（parseGroup）时传入，控制组分隔符与组字段顺序等校验行为。
    // doValidation（boolean）：总校验开关。为 true 时会严格检查报文开头的三个固定字段顺序，并将该标志传递给 parseGroup；为 false 时跳过开头三字段顺序检查。

    private void parseHeader(DataDictionary dd, ValidationSettings dds, boolean doValidation) throws InvalidMessage {
        // 判断是否开启了验证。只有在 doValidation 为 true 时，才强制校验消息头最前面的三个标准字段顺序。
        if (doValidation) {
            // 按 FIX 协议规范依次检查接下来的三个字段是否分别为：
            // BeginString（标签 8，如 FIX.4.4 / FIXT.1.1）
            // BodyLength（标签 9）
            // MsgType（标签 35）
            final boolean validHeaderFieldOrder = isNextField(dd, header, BeginString.FIELD)
                    && isNextField(dd, header, BodyLength.FIELD)
                    && isNextField(dd, header, MsgType.FIELD);
            if (!validHeaderFieldOrder) {
                // Invalid message preamble (first three fields) is a serious
                // condition and is handled differently from other message parsing errors.
                throw MessageUtils.newInvalidMessageException("Header fields out of order in " + messageData, MessageUtils.getMinimalMessage(messageData));
            }
        }
        // 从当前解析位置提取下一个 StringField，传入 dd 和 header 作为上下文，赋值给局部变量 field。
        StringField field = extractField(dd, header);
        // 当前提取到的 field 不为 null，且通过 isHeaderField(field, dd) 判定它属于消息头字段。
        while (field != null && isHeaderField(field, dd)) {
            // 将当前确认属于消息头的字段存入 this.header（Message.Header 实例，继承自 FieldMap）。
            header.setField(field);
            // 检查数据字典 dd 是否非空，且当前字段标签在 DataDictionary.HEADER_ID（"HEADER"）下是否是一个重复组（Repeating Group）的计数字段（如 NoHops）。
            if (dd != null && dd.isGroup(DataDictionary.HEADER_ID, field.getField())) {
                // 若当前字段是头部的重复组计数字段，调用 parseGroup 解析该重复组及其组内字段（可能包含嵌套组），并将解析出的组挂载到 header 上。
                parseGroup(DataDictionary.HEADER_ID, field, dd, dd, dds, header, doValidation);
            }

            field = extractField(dd, header);
        }
        // 将循环退出时读到的最后一个 field 回退（放回解析缓冲区/游标回退，即使该 field 为 null 也安全处理），保证紧随消息头之后的第一个非头字段不会被漏掉，而是由随后的 parseBody 正常读取。
        pushBack(field);
    }
    // 用于在解析消息头前导字段（parseHeader 在开启 doValidation 时检查 BeginString(8)、BodyLength(9)、MsgType(35) 顺序）时，判断下一个字段是否符合期望的标签号（tag），并在匹配时将其写入目标 Header。
    //
    private boolean isNextField(DataDictionary dd, Header fields, int tag) throws InvalidMessage {
        // 从当前解析位置提取下一个字段并赋值给局部常量 field
        final StringField field = extractField(dd, header);
        // 若已到达报文末尾（field == null），或提取到的字段标签号不等于期望的 tag（field.getTag() != tag），则返回 false
        if (field == null || field.getTag() != tag) {
            return false;
        }
        fields.setField(field);
        return true;
    }

    private String getMsgType() throws InvalidMessage {
        try {
            return header.getString(MsgType.FIELD);
        } catch (final FieldNotFound e) {
            throw MessageUtils.newInvalidMessageException(e.getMessage() + " in " + messageData, this);
        }
    }
    // 负责解析 FIX 协议消息体（Body）字段及消息体重复组的核心私有方法。
    // 循环提取字段并分流处理：遇到消息尾字段（Trailer Field）时回退并结束消息体解析；
    // 遇到误出现在消息体位置的头字段（Header Field）时先写入 header（并按校验配置决定是否抛出乱序异常）；其余字段则写入当前 Message（继承自 FieldMap 的消息体容器），并在匹配重复组计数字段时调用 parseGroup 递归解析。
    // sessionDataDictionary（DataDictionary）：会话层数据字典（FIX 4.x 中通常与应用字典相同，FIXT 1.1 中对应传输层/会话头定义），用于判定消息体中混入的字段是否为头部字段（isHeaderField）以及识别头部重复组（DataDictionary.HEADER_ID）。
    // applicationDataDictionary（DataDictionary）：应用层数据字典，用于提取字段时识别原始数据字段，并在当前消息类型（getMsgType()）下判定某字段是否为消息体重复组计数字段。
    //
    private void parseBody(DataDictionary sessionDataDictionary, DataDictionary applicationDataDictionary, ValidationSettings dds, boolean doValidation) throws InvalidMessage {
        // 提取消息体的第一个字段
        StringField field = extractField(applicationDataDictionary, this);
        while (field != null) {
            // 判断当前字段标签是否属于消息尾字段（isTrailerField(field.getField())，如 SignatureLength(93)、Signature(89)、CheckSum(10)）：
            if (isTrailerField(field.getField())) {
                // 将该尾部字段回退暂存，供随后的 parseTrailer 读取；
                pushBack(field);
                return;
            }
            // 若不是尾部字段，进一步判断该字段是否属于消息头字段
            if (isHeaderField(field, sessionDataDictionary)) {
                // An acceptance test requires the sequence number to
                // be available even if the related field is out of order
                setField(header, field);
                // Group case
                if (sessionDataDictionary != null && sessionDataDictionary.isGroup(DataDictionary.HEADER_ID, field.getField())) {
                    parseGroup(DataDictionary.HEADER_ID, field, sessionDataDictionary, sessionDataDictionary, dds, header, doValidation);
                }
                if (doValidation && sessionDataDictionary != null && dds.isCheckFieldsOutOfOrder()) {
                    throw new FieldException(SessionRejectReason.TAG_SPECIFIED_OUT_OF_REQUIRED_ORDER,
                            field.getTag());
                }
            } else {
            // 若字段既不是尾部字段也不是头部字段，则按常规消息体字段处理，进入 else 分支。
            // 若 applicationDataDictionary 非空，且在当前消息类型 getMsgType() 下该字段标签是一个重复组计数字段，则调用 parseGroup 解析该重复组并存入当前消息体（this）。
                setField(this, field);
                // Group case
                if (applicationDataDictionary != null && applicationDataDictionary.isGroup(getMsgType(), field.getField())) {
                    parseGroup(getMsgType(), field, applicationDataDictionary, applicationDataDictionary, dds, this, doValidation);
                }
            }

            field = extractField(applicationDataDictionary, this);
        }
    }

    private void setField(FieldMap fields, StringField field) {
        if (fields.isSetField(field)) {
            throw new FieldException(SessionRejectReason.TAG_APPEARS_MORE_THAN_ONCE, field.getTag());
        }
        fields.setField(field);
    }

    private void parseGroup(String msgType, StringField field, DataDictionary dd, DataDictionary parentDD, ValidationSettings dds, FieldMap parent, boolean doValidation)
            throws InvalidMessage {
        final DataDictionary.GroupInfo rg = dd.getGroup(msgType, field.getField());
        final DataDictionary groupDataDictionary = rg.getDataDictionary();
        final int[] fieldOrder = groupDataDictionary.getOrderedFields();
        int previousOffset = -1;
        final int groupCountTag = field.getField();
        // QFJ-533
        int declaredGroupCount = 0;
        try {
            declaredGroupCount = IntConverter.convert(field.getValue());
        } catch (final FieldConvertError e) {
            throw MessageUtils.newInvalidMessageException("Repeating group count requires an Integer but found '" + field.getValue() + "' in " + messageData, this);
        }
        parent.setField(groupCountTag, field);
        int firstField = dds.isFirstFieldInGroupIsDelimiter() ? -1 : rg.getDelimiterField();
        Group group = null;
        boolean inGroupParse = true;
        while (inGroupParse) {
            field = extractField(dd, group != null ? group : parent);
            if (field == null) {
                // QFJ-760: stop parsing since current position is greater than message length
                break;
            }
            int tag = field.getTag();
            boolean shouldCreateNewGroup = tag == firstField || (dds.isFirstFieldInGroupIsDelimiter() && firstField == -1);
            if (shouldCreateNewGroup) {
                firstField = tag;
                addGroupRefToParent(group, parent);
                group = new Group(groupCountTag, firstField, groupDataDictionary.getOrderedFields());
                group.setField(field);
                previousOffset = -1;
                // QFJ-742
                if (groupDataDictionary.isGroup(msgType, tag)) {
                    parseGroup(msgType, field, groupDataDictionary, parentDD, dds, group, doValidation);
                }
            } else if (groupDataDictionary.isGroup(msgType, tag)) {
                if (group != null) {
                    parseGroup(msgType, field, groupDataDictionary, parentDD, dds, group, doValidation);
                } else {
                    // QFJ-934: message should be rejected and not ignored when first field not found
                    throw newFieldExceptionMissingDelimiter(groupCountTag, firstField, tag);
                }
            } else if (groupDataDictionary.isField(tag)) {
                if (group != null) {
                    if (fieldOrder != null && dds.isCheckUnorderedGroupFields()) {
                        final int offset = indexOf(tag, fieldOrder);
                        if (offset > -1) {
                            if (offset <= previousOffset) {
                                // QFJ-792: add what we've already got and leave the rest to the validation (if enabled)
                                group.setField(field);
                                addGroupRefToParent(group, parent);
                                throw new FieldException(
                                        SessionRejectReason.REPEATING_GROUP_FIELDS_OUT_OF_ORDER, tag);
                            }
                            previousOffset = offset;
                        }
                    }
                    group.setField(field);
                } else {
                    throw newFieldExceptionMissingDelimiter(groupCountTag, firstField, tag);
                }
            } else {
                // QFJ-169/QFJ-791: handle unknown repeating group fields in the body
                if (!isTrailerField(tag) && !(DataDictionary.HEADER_ID.equals(msgType) || isHeaderField(field, dd))) {
                    if (checkFieldValidation(parent, parentDD, dds, field, msgType, doValidation, group)) {
                        continue;
                    }
                }
                pushBack(field);
                inGroupParse = false;
            }
        }
        // add what we've already got and leave the rest to the validation (if enabled)
        addGroupRefToParent(group, parent);
        // For later validation that the group size matches the parsed group count
        parent.setGroupCount(groupCountTag, declaredGroupCount);
    }

    private void addGroupRefToParent(Group group, FieldMap parent) {
        if (group != null) {
            parent.addGroupRef(group);
        }
    }

    private FieldException newFieldExceptionMissingDelimiter(final int groupCountTag, final int firstField, int tag) throws FieldException {
        return new FieldException(
                SessionRejectReason.REPEATING_GROUP_FIELDS_OUT_OF_ORDER, "The group " + groupCountTag
                + " must set the delimiter field " + firstField, tag);
    }

    private boolean checkFieldValidation(FieldMap parent, DataDictionary parentDD, ValidationSettings dds, StringField field, String msgType, boolean doValidation, Group group) throws FieldException {
        boolean isField = (parent instanceof Group) ? parentDD.isField(field.getTag()) : parentDD.isMsgField(msgType, field.getTag());
        if (!isField) {
            if (doValidation) {
                boolean fail = parentDD.checkFieldFailure(dds, field.getTag(), false);
                if (fail) {
                    throw new FieldException(SessionRejectReason.TAG_NOT_DEFINED_FOR_THIS_MESSAGE_TYPE, field.getTag());
                }
            }
            if (group == null) {
                throw new FieldException(
                        SessionRejectReason.REPEATING_GROUP_FIELDS_OUT_OF_ORDER, field.getTag());
            }
            group.setField(field);
            return true;
        }
        return false;
    }
    // 解析消息尾部
    private void parseTrailer(DataDictionary dd) throws InvalidMessage {
        StringField field = extractField(dd, trailer);
        while (field != null) {
            if (!isTrailerField(field, dd)) {
                throw new FieldException(SessionRejectReason.TAG_SPECIFIED_OUT_OF_REQUIRED_ORDER,
                        field.getTag());
            }
            trailer.setField(field);
            field = extractField(dd, trailer);
        }
    }
    // 判断是否是header字段
    static boolean isHeaderField(Field<?> field, DataDictionary dd) {
        return isHeaderField(field.getField())
                || (dd != null && dd.isHeaderField(field.getField()));
    }

    static boolean isHeaderField(int field) {
        switch (field) {
        case BeginString.FIELD:
        case BodyLength.FIELD:
        case MsgType.FIELD:
        case SenderCompID.FIELD:
        case TargetCompID.FIELD:
        case OnBehalfOfCompID.FIELD:
        case DeliverToCompID.FIELD:
        case SecureDataLen.FIELD:
        case MsgSeqNum.FIELD:
        case SenderSubID.FIELD:
        case SenderLocationID.FIELD:
        case TargetSubID.FIELD:
        case TargetLocationID.FIELD:
        case OnBehalfOfSubID.FIELD:
        case OnBehalfOfLocationID.FIELD:
        case DeliverToSubID.FIELD:
        case DeliverToLocationID.FIELD:
        case PossDupFlag.FIELD:
        case PossResend.FIELD:
        case SendingTime.FIELD:
        case OrigSendingTime.FIELD:
        case XmlDataLen.FIELD:
        case XmlData.FIELD:
        case MessageEncoding.FIELD:
        case LastMsgSeqNumProcessed.FIELD:
        case OnBehalfOfSendingTime.FIELD:
        case ApplVerID.FIELD:
        case CstmApplVerID.FIELD:
        case ApplExtID.FIELD:
        case NoHops.FIELD:
            return true;
        default:
            return false;
        }
    }

    static boolean isTrailerField(Field<?> field, DataDictionary dd) {
        return isTrailerField(field.getField())
                || (dd != null && dd.isTrailerField(field.getField()));
    }

    static boolean isTrailerField(int field) {
        switch (field) {
        case SignatureLength.FIELD:
        case Signature.FIELD:
        case CheckSum.FIELD:
            return true;
        default:
            return false;
        }
    }

    //
    // Extract field
    //
    private String messageData;
    private int position;
    private StringField pushedBackField;
    private boolean isGarbled = false;

    public void pushBack(StringField field) {
        pushedBackField = field;
    }
    // 负责从原始 FIX 报文字符串（messageData）当前游标位置（position）提取下一个 tag=value 字段并构造 StringField 的核心私有方法。
    // 不仅处理常规以 SOH（ASCII 0x01，即 '\001'）分隔的字段，还专门处理 FIX 原始数据字段（Data Field，如 RawData(96)、XmlData(213)、Signature(89) 等）——这类字段的 value 内部可能直接包含 SOH 字节，因此必须结合对应的长度字段（字节数）来定位真正的字段结束 SOH。
    // dataDictionary（DataDictionary）：数据字典，用于判断当前解析到的 tag 是否为原始数据字段（dataDictionary.isDataField(tag)）；可为 null。
    // fields（FieldMap）：当前正在填充的字段容器（如 header、this 消息体或 Group），当遇到原始数据字段时，从 fields 中读取其对应的长度字段值（fields.getInt(lengthField)）。
    private StringField extractField(DataDictionary dataDictionary, FieldMap fields)
            throws InvalidMessage {
        // 检查此前是否有通过 pushBack(...) 回退暂存的字段 pushedBackField。
        // 若有，先取出存入局部常量 f，将 pushedBackField 清空为 null，然后立即返回 f，不再移动 position 重复扫描报文。
        if (pushedBackField != null) {
            final StringField f = pushedBackField;
            pushedBackField = null;
            return f;
        }
        // 若当前扫描游标 position 已到达或超过 messageData 长度，说明报文已读取完毕，返回 null。
        if (position >= messageData.length()) {
            return null;
        }
        // 从 position 开始查找第一个等号 '=' 的字符索引，存入 equalsOffset。
        final int equalsOffset = messageData.indexOf('=', position);
        // 若未找到 '='（返回 -1），说明字段格式损坏，构造并抛出 InvalidMessage 异常。
        if (equalsOffset == -1) {
            throw MessageUtils.newInvalidMessageException("Equal sign not found in field in " + messageData, this);
        }
        // 声明局部整型变量 tag，用于保存解析出的 FIX 标签编号。
        int tag;
        try {
            // 截取 position 到 equalsOffset 之间的子串作为标签号
            tag = IntConverter.convert(messageData.substring(position, equalsOffset));
        } catch (final FieldConvertError e) {
            position = messageData.indexOf('\001', position + 1) + 1;
            throw MessageUtils.newInvalidMessageException("Bad tag format: " + e.getMessage() + " in " + messageData, this);
        }
        // 从 equalsOffset + 1（字段值的起始位置）开始查找第一个 SOH 分隔符索引，作为初步的字段结束位置 sohOffset。
        int sohOffset = messageData.indexOf('\001', equalsOffset + 1);
        if (sohOffset == -1) {
            throw MessageUtils.newInvalidMessageException("SOH not found at end of field: " + tag + " in " + messageData, this);
        }
        // 若提供了 dataDictionary 且 tag 是原始数据字段（如 FieldType.DATA）
        // 进入长度驱动的 SOH 精确定位分支。
        if (dataDictionary != null && dataDictionary.isDataField(tag)) {
            /* Assume length field is 1 less. */
            // 按 FIX 协议常规约定，多数数据字段（如 96=RawData、213=XmlData、351=EncodedIssuer）的长度字段标签号比数据字段小 1（如 95=RawDataLength、212=XmlDataLen、350=EncodedIssuerLen）。
            int lengthField = tag - 1;
            /* Special case for Signature which violates above assumption. */
            // 处理特例：标签 89（Signature）的长度字段不是 88，而是标签 93（SignatureLength）。
            if (tag == 89) {
                lengthField = 93;
            }
            int fieldLength;
            try {
                fieldLength = fields.getInt(lengthField);
            } catch (final FieldNotFound e) {
                throw MessageUtils.newInvalidMessageException("Did not find length field " + e.field + " required to parse data field " + tag + " in " + messageData, this);
            }

            // since length is in bytes but data is a string, and it may also contain an SOH,
            // we find the real field-ending SOH by checking the encoded bytes length
            // (we avoid re-encoding when the chars length equals the bytes length, e.g. ASCII text,
            // by assuming the chars length is always smaller than the encoded bytes length)
            // 注释说明了原因：fieldLength 是字节数，而原始数据内容可能内嵌 SOH 字符；对于 ASCII 等单字节编码，sohOffset - equalsOffset - 1（字符数）即可反映长度，若字符数小于 fieldLength 或按 CharsetSupport.getCharsetInstance() 编码后的字节数仍小于 fieldLength，说明当前 sohOffset 只是数据内部的 SOH 而非字段结尾。
            while (sohOffset - equalsOffset - 1 < fieldLength
                    && messageData.substring(equalsOffset + 1, sohOffset).getBytes(CharsetSupport.getCharsetInstance()).length < fieldLength) {
                sohOffset = messageData.indexOf('\001', sohOffset + 1);
                if (sohOffset == -1) {
                    throw MessageUtils.newInvalidMessageException("SOH not found at end of field: " + tag + " in " + messageData, this);
                }
            }
        }

        position = sohOffset + 1;
        return new StringField(tag, messageData.substring(equalsOffset + 1, sohOffset));
    }

    /**
     * Queries message structural validity.
     *
     * @return flag indicating whether the message has a valid structure
     */
    boolean hasValidStructure() {
        return exception == null;
    }

    public FieldException getException() {
        return exception;
    }

    /**
     * Returns the first invalid tag, which is all that can be reported
     * in the resulting FIX reject message.
     *
     * @return the first invalid tag
     */
    int getInvalidTag() {
        return exception != null ? exception.getField() : 0;
    }

    /**
     * Returns the msg type specified in a FIX message string.
     *
     * @param message the FIX message string
     * @return the message type
     * @throws MessageParseError (QF JNI compatibility)
     */
    public static MsgType identifyType(String message) throws MessageParseError {
        try {
            return new MsgType(MessageUtils.getMessageType(message));
        } catch (final InvalidMessage e) {
            throw new MessageParseError(e.getMessage(), e);
        }
    }

    boolean isGarbled() {
        return isGarbled;
    }
    
    void setGarbled(boolean isGarbled) {
        this.isGarbled = isGarbled;
    }

    StringBuilder getStringBuilder() {
        return STRING_CONTEXTS.get().stringBuilder;
    }
}
