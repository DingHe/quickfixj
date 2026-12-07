package quickfix;

/**
 * Represents a FIX message component.
 */
// QuickFIX/J 中用于表示 FIX 协议消息组件（Component，如 Instrument、Parties、SpreadOrBenchmarkCurveData 等可复用字段/组集合） 的抽象基类，继承自 FieldMap。
// 在 FIX XML 数据字典与代码生成的组件体系中，组件是一组逻辑上内聚、可被多条消息或组复用的字段与重复组集合。MessageComponent 自身继承 FieldMap 来存储组件内的字段与重复组，
// 并通过声明抽象方法 getFields() 与 getGroupFields() 约定子类须暴露组件定义的字段标签数组与重复组标签数组
public abstract class MessageComponent extends FieldMap {
    // 返回该组件在数据字典中定义的所有普通/基础字段标签编号组成的 int[] 数组
    protected abstract int[] getFields();
    // 返回该组件中包含的所有重复组（Repeating Group）计数字段标签编号组成的 int[] 数组，
    protected abstract int[] getGroupFields();

    protected MessageComponent() {
        super();
    }

    protected MessageComponent(int[] fieldOrder) {
        super(fieldOrder);
    }

    /**
     * Copies fields defined in the data dictionary inside this message component from specified source fields. This
     * method is not symmetric with {@link MessageComponent#copyTo(FieldMap)} method.
     *
     * @param fields source fields
     */
    public void copyFrom(FieldMap fields) {
        try {
            for (int componentField : getFields()) {
                if (fields.isSetField(componentField)) {
                    setField(componentField, fields.getField(componentField));
                }
            }
            for (int groupField : getGroupFields()) {
                if (fields.isSetField(groupField)) {
                    setField(groupField, fields.getField(groupField));
                    setGroups(groupField, fields.getGroups(groupField));
                }
            }
        } catch (FieldNotFound e) {
            // should not happen
        }
    }

    /**
     * Copies all fields inside this message component to specified destination fields. This method is not symmetric
     * with {@link MessageComponent#copyFrom(FieldMap)} method.
     *
     * @param fields destination fields
     */
    public void copyTo(FieldMap fields) {
        try {
            for (int componentField : this.fields.keySet()) {
                fields.setField(componentField, getField(componentField));
            }
            for (int groupField : this.groups.keySet()) {
                fields.setField(groupField, getField(groupField));
                fields.setGroups(groupField, getGroups(groupField));
            }
        } catch (FieldNotFound e) {
            // should not happen
        }
    }
}
