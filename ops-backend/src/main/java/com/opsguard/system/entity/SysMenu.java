package com.opsguard.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@TableName("sys_menu")
public class SysMenu {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long parentId;
    private String menuName;
    private String menuType;
    private String routePath;
    private String component;
    private String permCode;
    private String icon;
    private Integer sortOrder;
    private Integer visible;
    private LocalDateTime createdAt;

    @TableField(exist = false)
    private List<SysMenu> children = new ArrayList<>();
}
