/*
 * Copyright (c) 2020.
 * Author: Bernie G. (Gecko)
 */

package com.dragonblockentities.internal.gecko.util.json;

import com.dragonblockentities.internal.gecko.molang.IValue;
import com.dragonblockentities.internal.gecko.molang.MolangException;
import com.dragonblockentities.internal.gecko.molang.MolangParser;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.math.NumberUtils;
import com.dragonblockentities.internal.gecko.core.ConstantValue;
import com.dragonblockentities.internal.gecko.core.easing.EasingType;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.VectorKeyFrameList;
import com.dragonblockentities.internal.gecko.util.AnimationUtils;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Helper class to convert json to keyframes
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class JsonKeyFrameUtils {
    private static VectorKeyFrameList<KeyFrame<IValue>> convertJson(List<Map.Entry<String, JsonElement>> element,
                                                                    boolean isRotation, MolangParser parser) throws NumberFormatException, MolangException {
        IValue previousXValue = null;
        IValue previousYValue = null;
        IValue previousZValue = null;

        List<KeyFrame<IValue>> xKeyFrames = new ArrayList<>(element.size());
        List<KeyFrame<IValue>> yKeyFrames = new ArrayList<>(element.size());
        List<KeyFrame<IValue>> zKeyFrames = new ArrayList<>(element.size());

        for (int i = 0; i < element.size(); i++) {
            Map.Entry<String, JsonElement> keyframe = element.get(i);
            Map.Entry<String, JsonElement> previousKeyFrame = i == 0 ? null : element.get(i - 1);

            double previousTime = previousKeyFrame == null ? 0 : Double.parseDouble(previousKeyFrame.getKey());
            double time = NumberUtils.isNumber(keyframe.getKey()) ? Double.parseDouble(keyframe.getKey()) : 0;
            double duration = AnimationUtils.convertSecondsToTicks(time - previousTime);
            JsonElement frame = keyframe.getValue();
            JsonArray values = getKeyFrameVector(frame);
            IValue currentXValue = axis(parser, values.get(0), isRotation, true);
            IValue currentYValue = axis(parser, values.get(1), isRotation, true);
            IValue currentZValue = axis(parser, values.get(2), isRotation, false);
            boolean custom = frame.isJsonObject() && hasEasingType(frame);
            EasingType easing = custom ? getEasingType(frame) : EasingType.Linear;
            List<Double> args = custom && hasEasingArgs(frame) ? getEasingArgs(frame) : java.util.Collections.emptyList();
            KeyFrame<IValue> xKeyFrame = new KeyFrame<>(duration, i == 0 ? currentXValue : previousXValue, currentXValue, easing, args);
            KeyFrame<IValue> yKeyFrame = new KeyFrame<>(duration, i == 0 ? currentYValue : previousYValue, currentYValue, easing, args);
            KeyFrame<IValue> zKeyFrame = new KeyFrame<>(duration, i == 0 ? currentZValue : previousZValue, currentZValue, easing, args);

            previousXValue = currentXValue;
            previousYValue = currentYValue;
            previousZValue = currentZValue;

            xKeyFrames.add(xKeyFrame);
            yKeyFrames.add(yKeyFrame);
            zKeyFrames.add(zKeyFrame);
        }

        return new VectorKeyFrameList<>(xKeyFrames, yKeyFrames, zKeyFrames);
    }

    private static JsonArray getKeyFrameVector(JsonElement element) {
        if (element.isJsonArray()) {
            return element.getAsJsonArray();
        } else {
            return element.getAsJsonObject().get("vector").getAsJsonArray();
        }
    }

    private static boolean hasEasingType(JsonElement element) {
        return element.getAsJsonObject().has("easing") || element.getAsJsonObject().has("lerp_mode");
    }

    private static boolean hasEasingArgs(JsonElement element) {
        return element.getAsJsonObject().has("easingArgs");
    }

    private static EasingType getEasingType(JsonElement element) {
        final String easingString;
        if (element.getAsJsonObject().has("easing"))
            easingString = element.getAsJsonObject().get("easing").getAsString();
        else
            easingString = element.getAsJsonObject().get("lerp_mode").getAsString();
        try {
            final String uppercaseEasingString = Character.toUpperCase(easingString.charAt(0))
                + easingString.substring(1);
            EasingType easing = EasingType.valueOf(uppercaseEasingString);
            return easing;
        } catch (Exception e) {
            System.err.println("[GeckoLib] " + "Unknown easing type: {}" + easingString);
            throw new RuntimeException(e);
        }
    }

    private static List<Double> getEasingArgs(JsonElement element) {
        JsonArray values = element.getAsJsonObject().getAsJsonArray("easingArgs");
        List<Double> args = new ArrayList<>(values.size());
        for (JsonElement value : values) args.add(value.getAsDouble());
        return args;
    }

    /**
     * Convert json to a rotation key frame vector list. This method also converts
     * degrees to radians.
     *
     * @param element The keyframe parent json element
     * @param parser
     * @return the vector key frame list
     * @throws NumberFormatException The number format exception
     */
    public static VectorKeyFrameList<KeyFrame<IValue>> convertJsonToKeyFrames(
        List<Map.Entry<String, JsonElement>> element, MolangParser parser)
        throws NumberFormatException, MolangException {
        List<Map.Entry<String, JsonElement>> list = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : element) {
            if (entry.getValue() instanceof JsonObject && !((JsonObject) entry.getValue()).has("vector")) {
                JsonObject entryObj = ((JsonObject) entry.getValue());
                String timestamp = entry.getKey();
                double time = NumberUtils.isNumber(timestamp) ? Double.parseDouble(timestamp) : 0;

                if (entryObj.has("pre")) {
                    JsonElement postElement = entryObj.get("pre");
                    JsonArray array = postElement.isJsonArray() ? postElement.getAsJsonArray() : postElement.getAsJsonObject().getAsJsonArray("vector");
                    JsonObject object = new JsonObject();
                    object.add("vector", array);
                    if (entryObj.has("lerp_mode")) {
                        object.add("lerp_mode", entryObj.get("lerp_mode"));
                    }
                    list.add(new AbstractMap.SimpleEntry<>(timestamp, object));
                }

                if (entryObj.has("post")) {
                    JsonElement postElement = entryObj.get("post");
                    JsonArray array = postElement.isJsonArray() ? postElement.getAsJsonArray() : postElement.getAsJsonObject().getAsJsonArray("vector");
                    JsonObject object = new JsonObject();
                    object.add("vector", array);
                    if (entryObj.has("lerp_mode")) {
                        object.add("lerp_mode", entryObj.get("lerp_mode"));
                    }
                    list.add(new AbstractMap.SimpleEntry<>(String.valueOf(time + 0.0000001), object));
                }

                continue;
            }

            list.add(new AbstractMap.SimpleEntry<>(entry.getKey(), entry.getValue()));
        }
        return convertJson(list, false, parser);
    }

    /**
     * Convert json to normal json keyframes
     *
     * @param element The keyframe parent json element
     * @param parser
     * @return the vector key frame list
     * @throws NumberFormatException
     */
    public static VectorKeyFrameList<KeyFrame<IValue>> convertJsonToRotationKeyFrames(
        List<Map.Entry<String, JsonElement>> element, MolangParser parser)
        throws NumberFormatException, MolangException {
        List<Map.Entry<String, JsonElement>> list = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : element) {
            if (entry.getValue() instanceof JsonObject && !((JsonObject) entry.getValue()).has("vector")) {
                JsonObject entryObj = ((JsonObject) entry.getValue());
                String timestamp = entry.getKey();
                double time = NumberUtils.isNumber(timestamp) ? Double.parseDouble(timestamp) : 0;

                if (entryObj.has("pre")) {
                    JsonElement postElement = entryObj.get("pre");
                    JsonArray array = postElement.isJsonArray() ? postElement.getAsJsonArray() : postElement.getAsJsonObject().getAsJsonArray("vector");
                    JsonObject object = new JsonObject();
                    object.add("vector", array);
                    if (entryObj.has("lerp_mode")) {
                        object.add("lerp_mode", entryObj.get("lerp_mode"));
                    }
                    list.add(new AbstractMap.SimpleEntry<>(timestamp, object));
                }

                if (entryObj.has("post")) {
                    JsonElement postElement = entryObj.get("post");
                    JsonArray array = postElement.isJsonArray() ? postElement.getAsJsonArray() : postElement.getAsJsonObject().getAsJsonArray("vector");
                    JsonObject object = new JsonObject();
                    object.add("vector", array);
                    if (entryObj.has("lerp_mode")) {
                        object.add("lerp_mode", entryObj.get("lerp_mode"));
                    }
                    list.add(new AbstractMap.SimpleEntry<>(String.valueOf(time + 0.0000001), object));
                }

                continue;
            }

            list.add(new AbstractMap.SimpleEntry<>(entry.getKey(), entry.getValue()));
        }
        VectorKeyFrameList<KeyFrame<IValue>> frameList = convertJson(list, true, parser);
        return new VectorKeyFrameList(frameList.xKeyFrames, frameList.yKeyFrames, frameList.zKeyFrames);
    }

    private static IValue axis(MolangParser parser, JsonElement value, boolean rotation, boolean invert) {
        if (value.getAsJsonPrimitive().isString()) return parser.parseJson(value);
        double number = value.getAsDouble();
        return ConstantValue.fromDouble(rotation ? Math.toRadians(invert ? -number : number) : number);
    }
}
