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

import java.io.Serializable;

/**
 * Base class for FIX message fields. This class should be
 * abstract but that would break compatibility with the QF JNI
 * classes.
 */
// QuickFIX/J 中所有 FIX 协议消息字段（Field）的泛型基类（实现了 java.io.Serializable）。
// FIX 协议消息由若干 tag=value<SOH> 形式的字段组成。Field<T> 负责：
// 封装字段元数据与值：保存整型的 FIX 标签号（tag）以及泛型值对象（object，如 String、Integer、Double、Boolean、Date/LocalDateTime 等）。
// 懒格式化与字节缓存：按需将 tag 和 object 格式化为 FIX 线上的 tag=value 字符串（data），并在字符集不与单字节/ASCII 等价时缓存编码字节数组（dataBytes），避免重复拼接与编码开销。
// 提供协议编码辅助计算：供同包组件计算字段在 FIX 线上的字节长度（含尾部 SOH 分隔符字节）和校验和（Checksum，含尾部 SOH 字节）。
// 提供值相等性与兼容接口：支持按标签号与字段值比较相等性，并提供 getField() 等方法以兼容 QuickFIX/C++ 及 JNI 绑定。
public /*abstract*/ class Field<T> implements Serializable {
    static final long serialVersionUID = 7098326013456432197L;
    // 存储 FIX 协议中的字段标签编号（例如 35 表示 MsgType，55 表示 Symbol）。
    private int tag;
    // 存储字段的实际值对象（泛型类型 T）。
    private T object;
    // 缓存状态标志位，指示当前 tag 与 object 对应的格式化字符串 data（以及必要时的 dataBytes）是否已经计算并缓存。当修改 object 或 tag 时会被置为 false 以使缓存失效。
    private boolean isCalculated = false;
    // 缓存格式化后的 tag=value 字符串（不包含结尾的 SOH 字符，由 calculate() 生成）。
    private String data;
    // 当当前字符集与字符串长度/字节编码非等价时，
    // 缓存 data 按 CharsetSupport.getCharsetInstance() 编码后的字节数组
    private byte[] dataBytes;

    public Field(int field, T object) {
        this.tag = field;
        this.object = object;
    }

    /**
     * Gets the field's tag.
     *
     * @return the tag
     */
    public int getTag() {
        return tag;
    }

    /**
     * Gets the field's tag. (QF/C++ compatibility)
     *
     * @return the tag
     * @see quickfix.Field#getTag()
     */
    public int getField() {
        return getTag();
    }

    /**
     * Sets the field's value to the given object.
     *
     * @param object
     */
    protected void setObject(T object) {
        this.object = object;
        isCalculated = false;
    }

    /**
     * Get the field value
     *
     * @return an object representing the field's value
     */
    public T getObject() {
        return object;
    }

    /**
     * Returns the formatted field (tag=value<SOH>)
     *
     * @return the formatted field
     */
    @Override
    public String toString() {
        calculate();
        return data;
    }

    /*package*/ void toString(StringBuilder buffer) {
        if (isCalculated)
            buffer.append(data);
        else
            buffer.append(tag).append('=').append(objectAsString());
    }

    protected String objectAsString() {
        return object.toString();
    }

    public boolean equals(Object object) {
        return super.equals(object)
                || object instanceof Field
                   && tag == ((Field<?>) object).getField()
                   && getObject().equals(((Field<?>) object).getObject());
    }

    public int hashCode() {
        return object.hashCode();
    }

    /**
     * Returns the length of this field's FIX-encoded bytes (tag=value),
     * including the trailing SOH byte.
     *
     * @return the length of this field's encoded bytes
     */
    /*package*/ int getLength() {
        calculate();
        return (dataBytes != null ? dataBytes.length : data.length()) + 1;
    }

    /**
     * Returns the checksum of this field's FIX-encoded bytes (tag=value),
     * including the trailing SOH byte.
     *
     * @return the checksum of this field's encoded bytes
     */
    /*package*/ int getChecksum() {
        calculate();
        return ((dataBytes != null
                ? MessageUtils.checksum(dataBytes, false)
                : MessageUtils.checksum(CharsetSupport.getCharsetInstance(), data, false)) + 1) & 0xFF;
    }

    private void calculate() {
        if (isCalculated) {
            return;
        }
        StringBuilder buffer = new StringBuilder();
        toString(buffer);
        data = buffer.toString();
        if (!CharsetSupport.isStringEquivalent(CharsetSupport.getCharsetInstance()))
            dataBytes = data.getBytes(CharsetSupport.getCharsetInstance());
        isCalculated = true;
    }

    public void setTag(int tag) {
        this.tag = tag;
        isCalculated = false;
        calculate();
    }
}
