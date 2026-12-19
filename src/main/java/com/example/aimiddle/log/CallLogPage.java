package com.example.aimiddle.log;

import java.util.List;

public record CallLogPage(int page, int size, long total, List<CallLog> items) {
}
