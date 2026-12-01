package model.bo;

import model.bean.User;
import model.dao.UserInfoDAO;

/**
 * User info business object
 */
public class UserInfoBO {

    private UserInfoDAO userInfoDAO;

    public UserInfoBO() {
        this.userInfoDAO = new UserInfoDAO();
    }

    public User getUser(String username) {
        return userInfoDAO.getUserByUsername(username);
    }
}

