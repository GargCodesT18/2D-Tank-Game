package com.tankarena;

import javafx.application.Application;

/** Starts the Tank Arena desktop application. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Application.launch(GameApplication.class, args);
    }
}
