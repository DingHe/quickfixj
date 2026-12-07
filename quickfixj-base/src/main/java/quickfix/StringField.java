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

/**
 * A string-valued message field.
 */
// QuickFIX/J 中专门用于表示字符串类型（String）FIX 协议消息字段的类，继承自泛型基类 Field<String>。
public class StringField extends Field<String> {
    // 使用指定的 FIX 标签编号 field 构造一个 StringField 实例，并将初始字符串值默认设为空字符串 ""
    public StringField(int field) {
        super(field, "");
    }
    // 使用指定的 FIX 标签编号 field 和初始字符串值 data 构造一个 StringField 实例
    public StringField(int field, String data) {
        super(field, data);
    }
    // 将当前字段的字符串值更新为传入的 value
    public void setValue(String value) {
        setObject(value);
    }

    public String getValue() {
        return getObject();
    }

    public boolean valueEquals(String value) {
        return getValue().equals(value);
    }
}
