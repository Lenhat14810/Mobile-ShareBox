package com.example.shareboxapp.data;

import com.example.shareboxapp.data.Models.State;

public interface ShareBoxRepository {
    State demoState();
    String answer(String question);
}
