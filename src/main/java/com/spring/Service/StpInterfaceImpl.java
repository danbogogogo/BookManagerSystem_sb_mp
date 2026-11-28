package com.spring.Service;

import cn.dev33.satoken.stp.StpInterface;
import com.spring.pojo.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;


@Component
public class StpInterfaceImpl implements StpInterface {
//逻辑大概就是拿到用户的id然后从数据库里拿到这个用户的role,什么role给什么权限和
    @Autowired
    private UserService userService;
    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
       User user=userService.getById(String.valueOf(loginId));
        String role = user == null ? null : user.getRole();
        List<String> list = new ArrayList<String>();
       if("admin".equals(role)){
           list.add("user.add");
           list.add("user.update");
           list.add("user.get");
           list.add("user.delete");
           return list;
       }else if("user".equals(role)){
           list.add("user.get");
           return list;
       }
       return list;
    }

    /**
     * 返回一个账号所拥有的角色标识集合 (权限与角色可分开校验)
     */
    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        List<String> list = new ArrayList<String>();
        User user=userService.getById((String)loginId);
        String role = user == null ? null : user.getRole();
        if("admin".equals(role)){
            list.add("admin");
        }else if("user".equals(role)){
            list.add("user");
        }
        return list;
    }
}
