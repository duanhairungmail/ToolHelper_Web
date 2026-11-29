package com.toolhelper.mqttmodbus;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** 仅约束 I/O 位状态，拒绝数字和字符串的隐式布尔转换。 */
public final class StrictBooleanDeserializer extends ValueDeserializer<Boolean> {
    @Override public Boolean deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken()==JsonToken.VALUE_TRUE) return true;
        if (parser.currentToken()==JsonToken.VALUE_FALSE) return false;
        return context.reportInputMismatch(Boolean.class,"I/O 状态必须为 JSON boolean");
    }
}
