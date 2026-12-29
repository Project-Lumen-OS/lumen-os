// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package com.k2fsa.sherpa.onnx;

/**
 * The door to the library of sherpa-onnx (https://github.com/k2-fsa/sherpa-onnx, version 2.0.4, sherpa-onnx/jni/online-recognizer.cc). The
 * library finds this class, its methods, and the classes and fields below by their names and types, so none of them may be called
 * otherwise, and all are there also where nothing uses them. Their values are those of the library where nothing else is said.
 */
public final class OnlineRecognizer {
    static { System.loadLibrary("sherpa_onnx_jni"); }

    /** What a recogniser of a streaming transducer, a zipformer of the second kind, is made of. */
    public static final class Files {
        public String encoder, decoder, joiner, tokens, vocabulary;
    }

    private long ptr;

    /** {@code hintScore}: how much a word that was hinted at counts more than another one. IllegalStateException: the library cannot read the files. */
    public OnlineRecognizer(Files f, int threads, float hintScore) {
        OnlineRecognizerConfig c = new OnlineRecognizerConfig();
        c.modelConfig.transducer.encoder = f.encoder;
        c.modelConfig.transducer.decoder = f.decoder;
        c.modelConfig.transducer.joiner = f.joiner;
        c.modelConfig.tokens = f.tokens;
        c.modelConfig.numThreads = threads;
        c.modelConfig.modelType = "zipformer2";                       // else the library reads the model twice to find out
        c.modelConfig.modelingUnit = "bpe";
        c.modelConfig.bpeVocab = f.vocabulary;
        c.hotwordsScore = hintScore;
        ptr = newFromFile(c);
        if (ptr == 0) throw new IllegalStateException("the recogniser does not start");
    }

    /** One turn of speaking. {@code hints}: words that are likely, with a slash between them; empty for none. */
    public OnlineStream stream(String hints) { return new OnlineStream(createStream(ptr, hints)); }

    /** Enough was said for one more step. */
    public boolean ready(OnlineStream s) { return isReady(ptr, s.ptr); }

    public void step(OnlineStream s) { decode(ptr, s.ptr); }

    public String text(OnlineStream s) {
        OnlineRecognizerResult r = getResult(ptr, s.ptr);
        return r == null ? "" : r.text;
    }

    public void close() {
        long p = ptr;
        ptr = 0;
        if (p != 0) delete(p);
    }

    private native long newFromFile(OnlineRecognizerConfig config);
    private native void delete(long ptr);
    private native long createStream(long ptr, String hotwords);
    private native boolean isReady(long ptr, long streamPtr);
    private native void decode(long ptr, long streamPtr);
    private native OnlineRecognizerResult getResult(long ptr, long streamPtr);
}

final class OnlineRecognizerConfig {
    FeatureConfig featConfig = new FeatureConfig();
    OnlineModelConfig modelConfig = new OnlineModelConfig();
    OnlineLMConfig lmConfig = new OnlineLMConfig();
    OnlineCtcFstDecoderConfig ctcFstDecoderConfig = new OnlineCtcFstDecoderConfig();
    HomophoneReplacerConfig hr = new HomophoneReplacerConfig();
    EndpointConfig endpointConfig = new EndpointConfig();
    /** The end of a turn is the key or the silence, which the service measures. */
    boolean enableEndpoint;
    /** Four ways at once instead of the best letter each time: only so hints count. */
    String decodingMethod = "modified_beam_search";
    int maxActivePaths = 4;
    String hotwordsFile = "";
    float hotwordsScore;
    String ruleFsts = "", ruleFars = "";
    float blankPenalty;
}

final class FeatureConfig {
    int sampleRate = 16_000, featureDim = 80;
    float dither;
}

final class OnlineModelConfig {
    OnlineTransducerModelConfig transducer = new OnlineTransducerModelConfig();
    OnlineParaformerModelConfig paraformer = new OnlineParaformerModelConfig();
    OnlineZipformer2CtcModelConfig zipformer2Ctc = new OnlineZipformer2CtcModelConfig();
    OnlineNeMoCtcModelConfig neMoCtc = new OnlineNeMoCtcModelConfig();
    OnlineToneCtcModelConfig toneCtc = new OnlineToneCtcModelConfig();
    KaldiModelConfig kaldi = new KaldiModelConfig();
    String tokens = "", provider = "cpu", modelType = "", modelingUnit = "", bpeVocab = "";
    int numThreads = 1;
    boolean debug;
}

final class OnlineTransducerModelConfig {
    String encoder = "", decoder = "", joiner = "";
    QnnConfig qnnConfig = new QnnConfig();
}

final class QnnConfig {
    String backendLib = "", contextBinary = "", systemLib = "";
    boolean htpPerfMode;
}

final class OnlineParaformerModelConfig { String encoder = "", decoder = ""; }

final class OnlineZipformer2CtcModelConfig { String model = ""; }

final class OnlineNeMoCtcModelConfig { String model = ""; }

final class OnlineToneCtcModelConfig { String model = ""; }

final class KaldiModelConfig { String modelDir = ""; }

final class OnlineLMConfig {
    String model = "";
    float scale = 0.5f;
}

final class OnlineCtcFstDecoderConfig {
    String graph = "";
    int maxActive = 3_000;
}

final class HomophoneReplacerConfig { String lexicon = "", ruleFsts = ""; }

final class EndpointConfig { EndpointRule rule1 = new EndpointRule(), rule2 = new EndpointRule(), rule3 = new EndpointRule(); }

final class EndpointRule {
    boolean mustContainNonSilence;
    float minTrailingSilence, minUtteranceLength;
}

/** The library makes it. */
final class OnlineRecognizerResult {
    final String text;

    OnlineRecognizerResult(String text, String[] tokens, float[] timestamps, float[] probabilities) { this.text = text; }
}
