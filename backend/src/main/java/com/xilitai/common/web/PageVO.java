package com.xilitai.common.web;

import java.util.List;

/** 统一分页返回：items/total/page/size。 */
public record PageVO<T>(List<T> items, long total, int page, int size) {

    public PageVO {
        items = items == null ? List.of() : List.copyOf(items);
        if (page < 1) {
            page = 1;
        }
        if (size < 1) {
            size = 20;
        }
    }
}
