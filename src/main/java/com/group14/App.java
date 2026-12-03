package com.group14;

import com.group14.config.ApplicationContext;
import com.group14.exception.BankingException;
import com.group14.ui.UI;

public class App {
    public static void main(String[] args) {
        try (ApplicationContext ctx = new ApplicationContext()) {
            System.out.println("db ready");

            new UI(ctx).run();
            ctx.mongo().close();
            System.exit(0);
            
        } catch (BankingException e) {
            System.err.println("startup failed: " + e.getMessage());
            if (e.getCause() != null) {
                System.err.println("cause: " + e.getCause().getMessage());
            }
            System.exit(1);
        }                     
    }

}