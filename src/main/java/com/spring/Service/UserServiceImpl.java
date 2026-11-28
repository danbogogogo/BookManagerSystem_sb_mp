package com.spring.Service;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.spring.controller.BusinessException;
import com.spring.mapper.UserMapper;
import com.spring.pojo.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

//防御性校验
@Service
    public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {


@Autowired
private UserMapper userMapper;

    @Override
    public boolean addUser(User user) {

            if(user.getUserId() == null){
                return this.save(user);
            }else{
                throw new BusinessException("该学生已存在");
            }



    }

    @Override
    public boolean removeUser(String id) {
        User user=this.getById(id);
        if(user == null){
            throw new BusinessException("该学生不存在");

        }else{
            this.removeById(id);
            return true;
        }

    }

        @Override
        public boolean updateUser(User user) {

            if(user == null){
                throw new BusinessException("该学生不存在");

            }else{
                // role 不是普通资料，只有管理员能改：普通用户即使在请求体里塞 role=admin，
                // 这里也会把它抹成 null；MyBatis-Plus 默认跳过 null 字段，等于这一列完全不写。
                if (!StpUtil.hasRole("admin")) {
                    user.setRole(null);
                }
                this.updateById(user);
                return true;
            }


        }

    @Override
    public User selectUser(String id) {
        User user=this.getById(id);
        if(user == null){
            throw new BusinessException("该学生不存在");

        }
        return user;
    }
    // 自己的业务方法以后写在这里


    @Override
    public List<User> queryByPage(int pageSize, int currentPage, Integer age) {

        LambdaQueryWrapper<User> lqw=new LambdaQueryWrapper<>();
        IPage<User> page = new Page<>(currentPage, pageSize);
        lqw.eq(age!=null,User::getAge,age);
        userMapper.selectPage(page, lqw);
        //通过这个null判定,如果进行条件查询就并进来,没有的话还是原来的分页查询
        return page.getRecords();
    }

    @Override
    public void login(String userId, String password) {
        User user = this.getById(userId);
        // 用户不存在和密码错误返回同一句提示，避免被用来探测账号是否存在

        if (user == null || user.getPassword() == null || !user.getPassword().equals(password)) {
            throw new BusinessException("账号或密码错误");
        }
        StpUtil.login(userId);
    }


}
