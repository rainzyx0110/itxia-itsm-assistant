package com.itxia.attachment;

import java.nio.file.Path;

interface ImageUnderstandingService {
    String recognize(Path image);
}
