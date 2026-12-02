package com.example.sharebox.data;

import com.example.sharebox.data.Models.State;

public interface ShareBoxRepository {
    State demoState();
    String answer(String question);
}
