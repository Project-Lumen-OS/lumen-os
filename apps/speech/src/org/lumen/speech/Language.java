// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import java.util.List;
import java.util.Locale;

/**
 * The languages that Lumen Speech hears, each with its pack: a streaming model of a recogniser, at one commit of the place where its makers
 * give it out, with the size and the SHA-256 of every file. Nothing else is ever loaded. Both are under the Apache License 2.0 (NOTICE).
 */
enum Language {
    /** Vosk Small Russian Model Streaming, of Alpha Cephei. */
    RU("ru", "https://huggingface.co/alphacep/vosk-model-small-streaming-ru/resolve/e18123ee13f694036a1eea82eb43f9895387cb59/", false,
            new Pack.Part(Pack.ENCODER, "am-onnx/encoder.int8.onnx", 26_214_060, "e0db705e94ec35d803b1df4f40cda23d064e1142977c80ab288430b109777a9d"),
            new Pack.Part(Pack.DECODER, "am-onnx/decoder.int8.onnx", 1_326_289, "2b0df458692e1d090075c8249001136ef05240dd0d726a6b56552fd46c538b2d"),
            new Pack.Part(Pack.JOINER, "am-onnx/joiner.int8.onnx", 259_417, "b55784b071ab7512eab4c7c44e4f5478284ef33c83562cc6a249b972515a31e5"),
            new Pack.Part(Pack.TOKENS, "lang/tokens.txt", 6_388, "93bbbc0bae6b78c0bbb743d4aa9fded3bb5ff3aac5f0200e3a769a5a05e0fdf6"),
            new Pack.Part(Pack.PIECES, "lang/bpe.model", 246_184, "c7a756aeb3550417d6b2ed3efde9a7aa3eea54787d4eac011e9cce6090c9c64a")),
    /** The streaming zipformer of icefall for LibriSpeech. It writes capital letters only. */
    EN("en", "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/", true,
            new Pack.Part(Pack.ENCODER, "encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx", 71_082_637, "0d072fd4ef956294ba9db9e9a71a541ac70659095ec4934c8453d8b2fe740187"),
            new Pack.Part(Pack.DECODER, "decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx", 1_307_236, "98da299f471e38bb4e1a8df579b8cc9122d6039576a77e357b3c60f17dd83b02"),
            new Pack.Part(Pack.JOINER, "joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx", 259_335, "d944208d660d67c8d72cd2acaeac971fa5ceb8c80e76c1968148846fedd6e297"),
            new Pack.Part(Pack.TOKENS, "tokens.txt", 5_048, "49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb"),
            new Pack.Part(Pack.PIECES, "bpe.model", 244_865, "c53433de083c4a6ad12d034550ef22de68cec62c4f58932a7b6b8b2f1e743fa5"));

    /** The language as Android writes it, "ru". */
    final String code;
    /** The model knows capital letters only. */
    final boolean capitals;
    final Pack pack;

    Language(String code, String home, boolean capitals, Pack.Part... parts) {
        this.code = code;
        this.capitals = capitals;
        pack = new Pack(code, "https://github.com/Project-Lumen-OS/lumen-os/releases/download/speech-packs-1/" + code + "-", home, List.of(parts));
    }

    /** The one for "ru-RU" or "en"; null: Lumen Speech does not hear that language. */
    static Language of(String tag) {
        String asked = tag == null || tag.isEmpty() ? Locale.getDefault().getLanguage() : Locale.forLanguageTag(tag.replace('_', '-')).getLanguage();
        for (Language l : values()) if (l.code.equals(asked)) return l;
        return null;
    }
}
