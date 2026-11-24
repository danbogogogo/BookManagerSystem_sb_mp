package com.spring.Service;

import cn.dev33.satoken.stp.StpInterface;
import com.spring.pojo.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;


@Component
public class StpInterfaceImpl implements StpInterface {

    @Autowired
    private UserService userService;
    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        User user = userService.getById(String.valueOf(loginId));
        String role = user == null ? null : user.getRole();
        if ("admin".equals(role)) {
            List<String> listAdmin = new ArrayList<String>();
            listAdmin.add("100");
            listAdmin.add("user.add");
            listAdmin.add("user.update");
            listAdmin.add("user.get");
            listAdmin.add("user.delete");
            return listAdmin;
        } else if ("user".equals(role)) {
            List<String> listUser = new ArrayList<String>();
            listUser.add("101");
            listUser.add("user.get");
            listUser.add("art.*");
            return listUser;
        }
        return List.of();
    }

    /**
     * 返回一个账号所拥有的角色标识集合 (权限与角色可分开校验)
     */
    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        User user = userService.getById(String.valueOf(loginId));
        if (user != null && "admin".equals(user.getRole())) {
            return List.of("admin");
        }
        return List.of("user");
    }
}
