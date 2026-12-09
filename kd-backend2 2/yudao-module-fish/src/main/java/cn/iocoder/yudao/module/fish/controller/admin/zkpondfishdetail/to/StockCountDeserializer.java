package cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;

import java.io.IOException;

/** Jackson normally truncates decimal JSON numbers when binding a Long. A stock count is exact. */
public class StockCountDeserializer extends JsonDeserializer<DetailJsonItem> {
    @Override
    public DetailJsonItem deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        JsonNode item = parser.getCodec().readTree(parser);
        JsonNode count = item.path("fishNum");
        boolean integer = count.isIntegralNumber() && count.canConvertToLong()
                || count.isTextual() && count.textValue().matches("[0-9]+");
        if (!integer) {
            throw InvalidFormatException.from(parser, "每个鱼种都应填写非负整数尾数", count, Long.class);
        }
        return parser.getCodec().treeToValue(item, DetailJsonItem.class);
    }
}
