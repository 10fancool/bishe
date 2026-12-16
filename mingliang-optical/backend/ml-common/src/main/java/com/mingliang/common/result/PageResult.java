package com.mingliang.common.result;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 统一分页结构。
 */
@Data
public class PageResult<T> implements Serializable {

    private Long total;
    private List<T> list;

    public static <T> PageResult<T> of(Long total, List<T> list) {
        PageResult<T> p = new PageResult<>();
        p.total = total;
        p.list = list;
        return p;
    }
}
