package com.group14.service;

import com.group14.exception.UnauthorizedException;
import com.group14.model.Employee;
import com.group14.model.User;
import com.group14.model.enums.Role;

public record Session(long personId, String userName, String fullName, Role role) {

    public static Session emptySession(){
        return new Session(
            0,
            "",
            "",
            Role.NONE
        );
    }

    public static Session of(User user) {
        return new Session(
            user.getUserId(),
            user.getUserName(),
            user.getFullName(),
            user.getRole()
        );
    }
    
    public static Session of(Employee employee){
        return new Session(
            employee.getEmployeeId(),
            employee.getUserName(),
            employee.getFullName(),
            employee.getRole()
        );
    }

    public boolean isCustomer() {
        return role == Role.USER;
    }
    
    public boolean isEmployee() {
        return role == Role.EMPLOYEE;
    }

    static Session requireCustomer(Session session){
        if (session == null || !session.isCustomer()) {
            throw new UnauthorizedException("You must be logged in");
        }
        return session;
    }

    static Session requireEmployee(Session session){
        if (session == null || !session.isEmployee()) {
            throw new UnauthorizedException("An employee session is required for that action");
        }
        return session;
    }
}
