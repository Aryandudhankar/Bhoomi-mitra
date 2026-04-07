package com.digital.bhoomimitra;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.cardview.widget.CardView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.support.common.FileUtil;
import org.tensorflow.lite.support.common.TensorProcessor;
import org.tensorflow.lite.support.image.ImageProcessor;
import org.tensorflow.lite.support.image.TensorImage;
import org.tensorflow.lite.support.image.ops.ResizeOp;
import org.tensorflow.lite.support.label.TensorLabel;
import org.tensorflow.lite.support.tensorbuffer.TensorBuffer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class Disease extends Fragment {

    // --- Configuration ---
    private static final String MODEL_FILE = "plant_model_dynamic_2_16.tflite";
    private static final String LABEL_FILE = "labels.txt";
    private static final int INPUT_SIZE = 128;

    // --- Cerebras API Configuration ---
    private static final String CEREBRAS_API_KEY = "csk-mhmfjmt39632865d9ph4325w4dvv2hhwwepffwwew2jjpnx4";
    private final OkHttpClient client = new OkHttpClient();

    // --- Request Codes ---
    private static final int REQUEST_CAMERA = 100;
    private static final int REQUEST_GALLERY = 101;
    private static final int REQUEST_CROP = 102;
    private static final int PERMISSION_CAMERA = 200;

    // --- Views ---
    private ImageView cameraIcon, ivResultImage, btnSpeak, btnShare;
    private TextView uploadTitle, uploadSubtitle;
    private Button btnTakePhoto, btnUploadGallery;
    private CardView resultCard, howItWorksCard, uploadCard;
    private TextView tvDiseaseName, tvConfidence, tvTreatment;
    private MaterialButton btnChangeLanguage;

    // --- AI Variables ---
    private Interpreter tflite;
    private List<String> associatedAxisLabels;
    private TextToSpeech textToSpeech;

    // --- State ---
    private String currentLanguage = "English";
    private String lastDetectedDisease = "";
    private Bitmap currentCropImage; // NEW: To store the image for sharing

    public Disease() {}

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_disease, container, false);

        // 1. Initialize Views
        cameraIcon = view.findViewById(R.id.cameraIcon);
        ivResultImage = view.findViewById(R.id.ivResultImage);
        uploadTitle = view.findViewById(R.id.uploadTitle);
        uploadSubtitle = view.findViewById(R.id.uploadSubtitle);
        btnTakePhoto = view.findViewById(R.id.btnTakePhoto);
        btnUploadGallery = view.findViewById(R.id.btnUploadGallery);
        resultCard = view.findViewById(R.id.resultCard);
        howItWorksCard = view.findViewById(R.id.howItWorksCard);
        uploadCard = view.findViewById(R.id.uploadCard);

        tvDiseaseName = view.findViewById(R.id.tvDiseaseName);
        tvConfidence = view.findViewById(R.id.tvConfidence);
        tvTreatment = view.findViewById(R.id.tvTreatment);
        btnChangeLanguage = view.findViewById(R.id.btnChangeLanguage);

        btnSpeak = view.findViewById(R.id.btnSpeak);
        btnShare = view.findViewById(R.id.btnShare);

        // 2. Load Model & Initialize TTS
        try {
            MappedByteBuffer tfliteModel = FileUtil.loadMappedFile(requireContext(), MODEL_FILE);
            tflite = new Interpreter(tfliteModel);
            associatedAxisLabels = FileUtil.loadLabels(requireContext(), LABEL_FILE);
        } catch (IOException e) {
            Toast.makeText(getContext(), "Error loading AI Model: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }

        textToSpeech = new TextToSpeech(requireContext(), status -> {
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech.setLanguage(new Locale("en", "IN"));
            }
        });

        // 3. Listeners
        btnTakePhoto.setOnClickListener(v -> checkCameraPermission());
        btnUploadGallery.setOnClickListener(v -> openGallery());
        btnChangeLanguage.setOnClickListener(v -> showLanguageDialog());
        btnSpeak.setOnClickListener(v -> speakTreatment());
        btnShare.setOnClickListener(v -> shareToWhatsApp());

        return view;
    }

    // --- UPDATED: TEXT TO SPEECH LOGIC (PLAY/STOP TOGGLE) ---
    private void speakTreatment() {
        // 1. If it is already talking, STOP it and exit.
        if (textToSpeech != null && textToSpeech.isSpeaking()) {
            textToSpeech.stop();
            Toast.makeText(getContext(), "Audio stopped", Toast.LENGTH_SHORT).show();
            return;
        }

        // 2. If it is NOT talking, START reading the text.
        String text = tvTreatment.getText().toString();
        if (!text.isEmpty() && !text.contains("Please wait")) {
            Locale locale = new Locale("en", "IN");
            switch(currentLanguage) {
                case "Hindi": locale = new Locale("hi", "IN"); break;
                case "Marathi": locale = new Locale("mr", "IN"); break;
                case "Tamil": locale = new Locale("ta", "IN"); break;
                case "Telugu": locale = new Locale("te", "IN"); break;
                case "Kannada": locale = new Locale("kn", "IN"); break;
                case "Gujarati": locale = new Locale("gu", "IN"); break;
            }
            int result = textToSpeech.setLanguage(locale);
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Toast.makeText(requireContext(), "Voice not installed for " + currentLanguage, Toast.LENGTH_SHORT).show();
            } else {
                textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null, null);
            }
        }
    }

    // --- UPDATED: WHATSAPP SHARE IMAGE + TEXT LOGIC ---
    private void shareToWhatsApp() {
        String disease = tvDiseaseName.getText().toString();
        String treatment = tvTreatment.getText().toString();

        if (treatment.contains("Please wait") || disease.equals("Could not identify") || currentCropImage == null) {
            Toast.makeText(getContext(), "Please wait for the AI analysis to finish.", Toast.LENGTH_SHORT).show();
            return;
        }

        String shareText = "🌾 *BhoomiMitra Alert* 🌾\n\n" +
                "I just diagnosed *" + disease + "* on my farm.\n\n" +
                "Here is the recommended cure:\n" + treatment + "\n\n" +
                "📱 Download BhoomiMitra to protect your crops!";

        // Get the URI of the scanned image
        Uri imageUri = getImageUri(requireContext(), currentCropImage);

        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("image/*"); // Tell Android we are sharing an image
        intent.putExtra(Intent.EXTRA_STREAM, imageUri); // Attach the image
        intent.putExtra(Intent.EXTRA_TEXT, shareText); // Attach the text as the caption
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); // Give WhatsApp permission to read the image
        intent.setPackage("com.whatsapp");

        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            intent.setPackage(null);
            startActivity(Intent.createChooser(intent, "Share via"));
        }
    }

    private void checkCameraPermission() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(requireActivity(), new String[]{Manifest.permission.CAMERA}, PERMISSION_CAMERA);
        } else {
            openCamera();
        }
    }

    private void openCamera() {
        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        if (intent.resolveActivity(requireActivity().getPackageManager()) != null) {
            startActivityForResult(intent, REQUEST_CAMERA);
        } else {
            Toast.makeText(getContext(), "Camera not available", Toast.LENGTH_SHORT).show();
        }
    }

    private void openGallery() {
        Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        startActivityForResult(intent, REQUEST_GALLERY);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == Activity.RESULT_OK) {
            if (requestCode == REQUEST_CAMERA && data != null) {
                Bitmap photo = (Bitmap) data.getExtras().get("data");
                Uri tempUri = getImageUri(requireContext(), photo);
                performCrop(tempUri);
            } else if (requestCode == REQUEST_GALLERY && data != null) {
                Uri selectedImage = data.getData();
                performCrop(selectedImage);
            } else if (requestCode == REQUEST_CROP && data != null) {
                Bundle extras = data.getExtras();
                if (extras != null) {
                    Bitmap croppedImage = extras.getParcelable("data");
                    if (croppedImage != null) handleFinalImage(croppedImage);
                }
            }
        }
    }

    private void performCrop(Uri picUri) {
        try {
            Intent cropIntent = new Intent("com.android.camera.action.CROP");
            cropIntent.setDataAndType(picUri, "image/*");
            cropIntent.putExtra("crop", "true");
            cropIntent.putExtra("aspectX", 1);
            cropIntent.putExtra("aspectY", 1);
            cropIntent.putExtra("outputX", INPUT_SIZE);
            cropIntent.putExtra("outputY", INPUT_SIZE);
            cropIntent.putExtra("return-data", true);
            startActivityForResult(cropIntent, REQUEST_CROP);
        } catch (ActivityNotFoundException anfe) {
            Toast.makeText(getContext(), "Device doesn't support system cropping", Toast.LENGTH_SHORT).show();
            try {
                Bitmap bitmap = MediaStore.Images.Media.getBitmap(requireActivity().getContentResolver(), picUri);
                handleFinalImage(bitmap);
            } catch (IOException e) { e.printStackTrace(); }
        }
    }

    private Uri getImageUri(Context inContext, Bitmap inImage) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        inImage.compress(Bitmap.CompressFormat.JPEG, 100, bytes);
        String path = MediaStore.Images.Media.insertImage(inContext.getContentResolver(), inImage, "Temp_Crop", null);
        return Uri.parse(path);
    }

    private void handleFinalImage(Bitmap image) {
        cameraIcon.setImageResource(R.drawable.ic_camera);
        cameraIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        uploadTitle.setText("Analyzing...");
        uploadSubtitle.setVisibility(View.GONE);

        if (tflite != null) {
            processImage(image);
        } else {
            Toast.makeText(getContext(), "Model not loaded yet", Toast.LENGTH_SHORT).show();
        }
    }

    private void processImage(Bitmap bitmap) {
        ImageProcessor imageProcessor = new ImageProcessor.Builder()
                .add(new ResizeOp(INPUT_SIZE, INPUT_SIZE, ResizeOp.ResizeMethod.BILINEAR))
                .build();

        TensorImage tensorImage = new TensorImage(DataType.FLOAT32);
        tensorImage.load(bitmap);
        tensorImage = imageProcessor.process(tensorImage);

        TensorBuffer probabilityBuffer = TensorBuffer.createFixedSize(new int[]{1, associatedAxisLabels.size()}, DataType.FLOAT32);
        tflite.run(tensorImage.getBuffer(), probabilityBuffer.getBuffer());

        TensorProcessor probabilityProcessor = new TensorProcessor.Builder().build();
        Map<String, Float> labeledProbability = new TensorLabel(associatedAxisLabels, probabilityProcessor.process(probabilityBuffer)).getMapWithFloatValue();

        float maxConfidence = 0;
        String bestLabel = "Unknown";

        for (Map.Entry<String, Float> entry : labeledProbability.entrySet()) {
            if (entry.getValue() > maxConfidence) {
                maxConfidence = entry.getValue();
                bestLabel = entry.getKey();
            }
        }
        showResult(bestLabel, maxConfidence, bitmap);
    }

    private void showResult(String diseaseRawName, float confidence, Bitmap image) {
        // Save the image so we can share it later
        currentCropImage = image;

        resultCard.setVisibility(View.VISIBLE);
        howItWorksCard.setVisibility(View.GONE);
        ivResultImage.setImageBitmap(image);

        btnSpeak.setVisibility(View.GONE);
        btnShare.setVisibility(View.GONE);

        if (confidence < 0.70) {
            tvDiseaseName.setText("Could not identify");
            tvDiseaseName.setTextColor(Color.GRAY);
            tvConfidence.setText("Confidence: Low");
            tvTreatment.setText("The image is unclear.\n• Get closer to the leaf.\n• Ensure good lighting.");
            uploadTitle.setText("Upload Crop Image");
            btnChangeLanguage.setVisibility(View.GONE);
            return;
        }

        String displayName = diseaseRawName.replace("_", " ").replace("  ", " ");
        tvDiseaseName.setText(displayName);
        tvConfidence.setText(String.format("Confidence: %.1f%%", confidence * 100));

        boolean isHealthy = diseaseRawName.toLowerCase().contains("healthy");

        if (isHealthy) {
            tvDiseaseName.setTextColor(Color.parseColor("#2E7D32"));
            tvTreatment.setText("Good news! Your crop looks healthy.\n\n• Keep monitoring water levels.\n• Ensure soil nutrients are balanced.");
            btnChangeLanguage.setVisibility(View.GONE);
            uploadTitle.setText("Upload Crop Image");

            btnSpeak.setVisibility(View.VISIBLE);
            btnShare.setVisibility(View.VISIBLE);
        } else {
            tvDiseaseName.setTextColor(Color.parseColor("#C62828"));
            lastDetectedDisease = displayName;
            btnChangeLanguage.setVisibility(View.VISIBLE);
            btnChangeLanguage.setText("Translate: " + currentLanguage);

            fetchTreatmentFromCerebras(lastDetectedDisease, currentLanguage);
        }
        resultCard.getParent().requestChildFocus(resultCard, resultCard);
    }

    private void showLanguageDialog() {
        String[] languages = {"English", "Hindi", "Marathi", "Tamil", "Telugu", "Kannada", "Gujarati"};
        new android.app.AlertDialog.Builder(requireContext())
                .setTitle("Select Language")
                .setItems(languages, (dialog, which) -> {
                    currentLanguage = languages[which];
                    btnChangeLanguage.setText("Translate: " + currentLanguage);

                    if (!lastDetectedDisease.isEmpty()) {
                        btnSpeak.setVisibility(View.GONE);
                        btnShare.setVisibility(View.GONE);
                        fetchTreatmentFromCerebras(lastDetectedDisease, currentLanguage);
                    }
                })
                .show();
    }

    private void fetchTreatmentFromCerebras(String diseaseName, String language) {
        tvTreatment.setText("Generating treatment in " + language + "... Please wait \u23F3");

        String url = "https://api.cerebras.ai/v1/chat/completions";
        JSONObject jsonBody = new JSONObject();
        try {
            jsonBody.put("model", "qwen-3-235b-a22b-instruct-2507");
            JSONObject message = new JSONObject();
            message.put("role", "user");

            String prompt = "You are an expert Indian agriculturist. A farmer's crop is diagnosed with '" + diseaseName + "'. " +
                    "Reply ONLY in " + language + " script. " +
                    "You MUST strictly follow this exact format using these emojis:\n\n" +
                    "🌿 Disease & Cause: [Name of disease and brief cause]\n\n" +
                    "💊 Treatment: [Organic cure first, then chemical if needed]\n\n" +
                    "✂️ Immediate steps: [e.g., remove infected parts, isolate plant]\n\n" +
                    "🔄 Prevention: [Tips to prevent this in the future]";

            message.put("content", prompt);
            JSONArray messagesArray = new JSONArray();
            messagesArray.put(message);
            jsonBody.put("messages", messagesArray);
        } catch (JSONException e) { e.printStackTrace(); }

        RequestBody body = RequestBody.create(jsonBody.toString(), MediaType.get("application/json; charset=utf-8"));
        Request request = new Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer " + CEREBRAS_API_KEY)
                .post(body)
                .build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (isAdded()) requireActivity().runOnUiThread(() -> {
                    tvTreatment.setText("Error fetching treatment: " + e.getMessage());
                    uploadTitle.setText("Upload Crop Image");
                });
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                if (!isAdded()) return;
                String respBody = response.body().string();

                if (!response.isSuccessful()) {
                    requireActivity().runOnUiThread(() -> {
                        tvTreatment.setText("API Error: " + respBody);
                        uploadTitle.setText("Upload Crop Image");
                    });
                    return;
                }

                try {
                    JSONObject json = new JSONObject(respBody);
                    String answer = json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");

                    requireActivity().runOnUiThread(() -> {
                        tvTreatment.setText(answer);
                        uploadTitle.setText("Upload Crop Image");
                        btnSpeak.setVisibility(View.VISIBLE);
                        btnShare.setVisibility(View.VISIBLE);
                    });
                } catch (Exception e) {
                    requireActivity().runOnUiThread(() -> {
                        tvTreatment.setText("Parsing Error: " + e.getMessage());
                        uploadTitle.setText("Upload Crop Image");
                    });
                }
            }
        });
    }

    @Override
    public void onDestroy() {
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
        }
        if (tflite != null) tflite.close();
        super.onDestroy();
    }
}