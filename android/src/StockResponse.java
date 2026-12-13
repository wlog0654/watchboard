package dev.watchboard.app;

import org.json.JSONException;
import org.json.JSONObject;

final class StockResponse {
    static final String SLUG = BoardConfig.SLUG;

    static boolean isAvailable(JSONObject product) throws JSONException {
        String status = product.getString("stock_status");
        Object soldOut = product.get("is_sold_out");
        if (!SLUG.equals(product.getString("slug")) || !(soldOut instanceof Boolean)) {
            throw new JSONException("商品或售罄标记与预期不符");
        }
        boolean available;
        switch (status) {
            case "in_stock":
            case "low_stock":
            case "unlimited":
                available = true;
                break;
            case "out_of_stock":
                available = false;
                break;
            default:
                throw new JSONException("未知库存状态：" + status);
        }
        if (available == (Boolean) soldOut) throw new JSONException("库存状态与售罄标记冲突");
        return available;
    }
}
