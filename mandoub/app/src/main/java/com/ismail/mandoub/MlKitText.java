package com.ismail.mandoub;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * Google's on-device text recogniser, used for the numbers.
 *
 * Its Latin model is inside the APK and runs offline. It has no Arabic model,
 * so this class only ever supplies the numeric columns (بوليصة / قيمة / عدد /
 * تليفون); the Arabic cells still go through Tesseract. What it adds is a
 * printed digit read that holds up on a photographed sheet, plus the box of
 * every word, which is what the cell geometry is built from.
 */
final class MlKitText {

    private MlKitText() {
    }

    /** Every word ML Kit saw, with its box. Empty when the engine fails. */
    static List<Ocr.Word> read(Bitmap page) {
        List<Ocr.Word> out = new ArrayList<>();
        TextRecognizer recognizer = null;
        try {
            recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            Text text = Tasks.await(recognizer.process(InputImage.fromBitmap(page, 0)));
            for (Text.TextBlock block : text.getTextBlocks()) {
                for (Text.Line line : block.getLines()) {
                    for (Text.Element element : line.getElements()) {
                        Rect box = element.getBoundingBox();
                        String s = element.getText();
                        if (box == null || s == null || s.trim().isEmpty()) continue;
                        Float c = element.getConfidence();
                        int conf = c == null ? -1 : Math.round(c * 100f);
                        out.add(new Ocr.Word(s.trim(), conf, box.left, box.top, box.right, box.bottom));
                    }
                }
            }
        } catch (Throwable t) {
            return new ArrayList<>();
        } finally {
            if (recognizer != null) {
                try {
                    recognizer.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }
}
