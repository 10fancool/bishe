package com.mingliang.user.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class MenuVO {

    private Long id;
    private Long parentId;
    private String name;
    private String path;
    private String perm;
    private String icon;
    private Integer type;
    private Integer sort;
    private List<MenuVO> children = new ArrayList<>();
}
