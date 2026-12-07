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
// quickfix.ValidationSettings 是 QuickFIX/J 中用于配置 FIX 协议消息解析与数据字典（DataDictionary）校验行为开关 的配置类。
// 在对接不同交易对手、交易所或历史/非标 FIX 报文时，协议严格度往往需要按需调整。
// ValidationSettings 将各项校验策略封装为布尔开关，供 Message 解析（如 parseHeader、parseBody、parseGroup）与 DataDictionary 校验（如 validate、iterate、checkField、checkHasValue、checkValue）读取，从而在严格合规校验与宽容兼容解析之间灵活切换。
public class ValidationSettings {
    // 控制是否检查字段乱序（true 表示检查，乱序头部字段会触发 TAG_SPECIFIED_OUT_OF_REQUIRED_ORDER；false 表示不检查）。
    boolean checkFieldsOutOfOrder = true;
    // 控制是否检查字段为空值（true 表示检查，空字符串字段会触发 TAG_SPECIFIED_WITHOUT_A_VALUE；false 表示允许空值，格式校验时也可跳过空串）。
    boolean checkFieldsHaveValues = true;
    // 控制是否校验用户自定义标签字段（通常指标签号大于等于 5000 的字段；true 表示校验，false 表示放宽对未在消息中声明的用户自定义字段的检查）。
    boolean checkUserDefinedFields = true;
    // 控制是否检查重复组（Repeating Group）内字段的顺序是否符合数据字典定义的顺序
    boolean checkUnorderedGroupFields = true;
    // 控制是否允许消息中出现未在当前消息类型定义中的标准/非自定义字段（false 表示不允许并按规则报错；true 表示允许未知消息字段通过）。
    boolean allowUnknownMessageFields = false;
    // 控制是否允许未在数据字典枚举列表中定义的字段值（false 表示严格对照数据字典校验枚举值，不合法抛出 IncorrectTagValue；true 表示允许未知枚举值，跳过枚举值校验）。
    boolean allowUnknownEnumValues = false;
    // 控制解析重复组时是否将组内遇到的首个字段作为重复组分隔符（Delimiter）（false 表示严格按数据字典配置的分隔符字段识别新组实例；true 表示使用报文中组的首个字段作为分隔符，需与关闭 checkUnorderedGroupFields 配合使用）。
    boolean firstFieldInGroupIsDelimiter = false;

    public ValidationSettings() {}

    public ValidationSettings(ValidationSettings validationSettings) {
        this.checkFieldsOutOfOrder = validationSettings.checkFieldsOutOfOrder;
        this.checkFieldsHaveValues = validationSettings.checkFieldsHaveValues;
        this.checkUserDefinedFields = validationSettings.checkUserDefinedFields;
        this.checkUnorderedGroupFields = validationSettings.checkUnorderedGroupFields;
        this.allowUnknownMessageFields = validationSettings.allowUnknownMessageFields;
        this.allowUnknownEnumValues = validationSettings.allowUnknownEnumValues;
        this.firstFieldInGroupIsDelimiter = validationSettings.firstFieldInGroupIsDelimiter;
    }

    /**
     * Controls whether out of order fields are checked.
     *
     * @param flag true = checked, false = not checked
     */
    public void setCheckFieldsOutOfOrder(boolean flag) {
        checkFieldsOutOfOrder = flag;
    }

    public boolean isCheckFieldsOutOfOrder() {
        return checkFieldsOutOfOrder;
    }

    public boolean isCheckUnorderedGroupFields() {
        return checkUnorderedGroupFields;
    }

    public boolean isCheckFieldsHaveValues() {
        return checkFieldsHaveValues;
    }

    public boolean isCheckUserDefinedFields() {
        return checkUserDefinedFields;
    }

    public boolean isAllowUnknownMessageFields() {
        return allowUnknownMessageFields;
    }

    public boolean isFirstFieldInGroupIsDelimiter() {
        return firstFieldInGroupIsDelimiter;
    }

    /**
     * Controls whether group fields are in the same order
     *
     * @param flag true = checked, false = not checked
     */
    public void setCheckUnorderedGroupFields(boolean flag) {
        checkUnorderedGroupFields = flag;
    }

    /**
     * Controls whether empty field values are checked.
     *
     * @param flag true = checked, false = not checked
     */
    public void setCheckFieldsHaveValues(boolean flag) {
        checkFieldsHaveValues = flag;
    }

    /**
     * Controls whether user defined fields are checked.
     *
     * @param flag true = checked, false = not checked
     */
    public void setCheckUserDefinedFields(boolean flag) {
        checkUserDefinedFields = flag;
    }

    public void setAllowUnknownMessageFields(boolean allowUnknownFields) {
        allowUnknownMessageFields = allowUnknownFields;
    }

    public boolean isAllowUnknownEnumValues() {
        return allowUnknownEnumValues;
    }

    /**
     * Controls whether unknown enumeration values are allowed,
     * i.e. whether the validation of field values against the
     * enumerated values defined in the data dictionary is skipped.
     *
     * @param allowUnknownEnumValues true = allowed (not validated), false = validated
     */
    public void setAllowUnknownEnumValues(boolean allowUnknownEnumValues) {
        this.allowUnknownEnumValues = allowUnknownEnumValues;
    }

    /**
     * Controls whether any field which is
     * first in the repeating group would be used as delimiter
     *
     * @param flag true = use first field from message, false = follow data dictionary
     * Must be used with disabled {@link #setCheckUnorderedGroupFields(boolean)}
     */
    public void setFirstFieldInGroupIsDelimiter(boolean flag) {
        firstFieldInGroupIsDelimiter = flag;
    }
}
