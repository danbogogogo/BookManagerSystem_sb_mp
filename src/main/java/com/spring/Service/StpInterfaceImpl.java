package com.spring.Service;

import cn.dev33.satoken.stp.StpInterface;
import com.spring.mapper.UserMapper;
import com.spring.pojo.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// satoken/StpInterfaceImpl.java
@Component
public class StpInterfaceImpl implements StpInterface {

    @Autowired
    private UserMapper userMapper;

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        // loginId 就是登录时传的 user_id（字符串，如 "admin"、"seed-user-001"）
        User user = userMapper.selectById(loginId.toString());
        if (user == null) {
            return Collections.emptyList();
        }
        // 直接返回数据库里的 role："admin" 或 "user"
        return Collections.singletonList(user.getRole());
    }

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        User user = userMapper.selectById(loginId.toString());
        if (user == null) {
            return Collections.emptyList();
        }
        List<String> list = new ArrayList<>();
        if ("admin".equals(user.getRole())) {
            list.add("user:list");
            list.add("user:add");
            list.add("user:delete");
        }
        list.add("user:read");   // 所有人都能读
        return list;
    }
}







//@Component
//public class StpInterfaceImpl implements StpInterface {
//    @Override
//    public List<String> getPermissionList(Object loginId, String loginType) {
//        if(loginId.equals("admin")){
//            List<String> listAdmin = new ArrayList<String>();
//            listAdmin.add("100");
//            listAdmin.add("user.add");
//            listAdmin.add("user.update");
//            listAdmin.add("user.get");
//            listAdmin.add("user.delete");
//            return listAdmin;
//        }else{
//            List<String> listUser = new ArrayList<String>();
//            listUser.add("101");
//            listUser.add("user.get");
//            listUser.add("art.*");
//            return listUser;
//        }
//        // 本 list 仅做模拟，实际项目中要根据具体业务逻辑来查询权限
//
//
//    }
//
//    /**
//     * 返回一个账号所拥有的角色标识集合 (权限与角色可分开校验)
//     */
//    @Override
//    public List<String> getRoleList(Object loginId, String loginType) {
//        if(loginId.equals("100")){
//            return List.of("admin");
//        }else{
//            return List.of("user");
//        }
//        // 本 list 仅做模拟，实际项目中要根据具体业务逻辑来查询角色
//
//    }
//}
