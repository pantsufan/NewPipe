package org.schabi.newpipe.extractor.sponsorblock;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.stream.StreamInfo;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;

public final class SponsorBlockExtractorHelper {

    public static final String OFFICIAL_API_URL = "https://sponsor.ajay.app/api/";

    private SponsorBlockExtractorHelper() {
    }

    public static SponsorBlockSegment[] getSegments(
            final StreamInfo streamInfo,
            final SponsorBlockApiSettings apiSettings,
            final String apiUrl) throws UnsupportedEncodingException {
        if (streamInfo.getServiceId() != ServiceList.YouTube.getServiceId()) {
            return new SponsorBlockSegment[0];
        }

        final String videoId = streamInfo.getId().split("\\?")[0];
        final ArrayList<String> categoryParamList = new ArrayList<>();

        if (apiSettings.includeSponsorCategory) {
            categoryParamList.add(SponsorBlockCategory.SPONSOR.getApiName());
        }
        if (apiSettings.includeIntroCategory) {
            categoryParamList.add(SponsorBlockCategory.INTRO.getApiName());
        }
        if (apiSettings.includeOutroCategory) {
            categoryParamList.add(SponsorBlockCategory.OUTRO.getApiName());
        }
        if (apiSettings.includeInteractionCategory) {
            categoryParamList.add(SponsorBlockCategory.INTERACTION.getApiName());
        }
        if (apiSettings.includeHighlightCategory) {
            categoryParamList.add(SponsorBlockCategory.HIGHLIGHT.getApiName());
        }
        if (apiSettings.includeSelfPromoCategory) {
            categoryParamList.add(SponsorBlockCategory.SELF_PROMO.getApiName());
        }
        if (apiSettings.includeMusicCategory) {
            categoryParamList.add(SponsorBlockCategory.NON_MUSIC.getApiName());
        }
        if (apiSettings.includePreviewCategory) {
            categoryParamList.add(SponsorBlockCategory.PREVIEW.getApiName());
        }
        if (apiSettings.includeFillerCategory) {
            categoryParamList.add(SponsorBlockCategory.FILLER.getApiName());
        }

        if (categoryParamList.isEmpty()) {
            return new SponsorBlockSegment[0];
        }

        final String categoryParams = URLEncoder.encode(
                "[\"" + String.join("\",\"", categoryParamList) + "\"]", "UTF-8");
        final String actionParams = URLEncoder.encode("[\"skip\",\"poi\"]", "UTF-8");

        final String videoIdHash;
        try {
            videoIdHash = toSha256(videoId);
        } catch (final NoSuchAlgorithmException e) {
            return new SponsorBlockSegment[0];
        }

        final String baseUrl = normalizeApiUrl(apiUrl);
        final String url = baseUrl + "skipSegments/" + videoIdHash.substring(0, 4)
                + "?categories=" + categoryParams
                + "&actionTypes=" + actionParams
                + "&userAgent=Mozilla/5.0";

        JsonArray responseArray = null;
        try {
            final String responseBody = NewPipe.getDownloader().get(url).responseBody();
            responseArray = JsonParser.array().from(responseBody);
        } catch (final ReCaptchaException | IOException | JsonParserException ignored) {
        }

        if (responseArray == null) {
            return new SponsorBlockSegment[0];
        }

        final ArrayList<SponsorBlockSegment> result = new ArrayList<>();
        for (final Object obj1 : responseArray) {
            final JsonObject jObj1 = (JsonObject) obj1;
            final String responseVideoId = jObj1.getString("videoID");
            if (!videoId.equals(responseVideoId)) {
                continue;
            }

            final JsonArray segmentArray = jObj1.getArray("segments");
            if (segmentArray == null) {
                continue;
            }

            for (final Object obj2 : segmentArray) {
                final JsonObject jObj2 = (JsonObject) obj2;
                final JsonArray segmentInfo = jObj2.getArray("segment");
                if (segmentInfo == null || segmentInfo.size() < 2) {
                    continue;
                }

                final String uuid = jObj2.getString("UUID");
                final double startTime = segmentInfo.getDouble(0) * 1000;
                final double endTime = segmentInfo.getDouble(1) * 1000;
                final String category = jObj2.getString("category");
                final String action = jObj2.getString("actionType");

                result.add(new SponsorBlockSegment(
                        uuid,
                        startTime,
                        endTime,
                        SponsorBlockCategory.fromApiName(category),
                        SponsorBlockAction.fromApiName(action),
                        streamInfo.getServiceId()));
            }
        }

        return result.toArray(new SponsorBlockSegment[0]);
    }

    public static Response submitSponsorBlockSegment(
            final StreamInfo streamInfo,
            final SponsorBlockSegment segment,
            final String apiUrl,
            final String userId)
            throws IOException, ReCaptchaException {
        if (segment.category == SponsorBlockCategory.PENDING) {
            return null;
        }

        final String videoId = streamInfo.getId().split("\\?")[0];
        final String actionType = segment.category == SponsorBlockCategory.HIGHLIGHT
                ? "poi"
                : "skip";

        final double startInSeconds = segment.startTime / 1000.0;
        final double endInSeconds = segment.category == SponsorBlockCategory.HIGHLIGHT
                ? startInSeconds
                : segment.endTime / 1000.0;

        final String url = normalizeApiUrl(apiUrl) + "skipSegments?"
                + "videoID=" + videoId
                + "&startTime=" + startInSeconds
                + "&endTime=" + endInSeconds
                + "&category=" + segment.category.getApiName()
                + "&userID=" + userId
                + "&userAgent=NewPipe/1.0"
                + "&actionType=" + actionType;
        return NewPipe.getDownloader().post(url, null, new byte[0]);
    }

    public static Response submitSponsorBlockSegmentVote(
            final String uuid,
            final String apiUrl,
            final int vote,
            final String userId)
            throws IOException, ReCaptchaException {
        final String url = normalizeApiUrl(apiUrl) + "voteOnSponsorTime?"
                + "UUID=" + uuid
                + "&userID=" + userId
                + "&type=" + vote;
        return NewPipe.getDownloader().post(url, null, new byte[0]);
    }

    public static String getApiUrl(final StreamInfo streamInfo) {
        return OFFICIAL_API_URL;
    }

    public static String getApiUrl(final int serviceId) {
        return OFFICIAL_API_URL;
    }

    private static String normalizeApiUrl(final String apiUrl) {
        if (apiUrl == null || apiUrl.isEmpty()) {
            return OFFICIAL_API_URL;
        }
        return apiUrl.endsWith("/") ? apiUrl : apiUrl + "/";
    }

    private static String toSha256(final String input) throws NoSuchAlgorithmException {
        final MessageDigest digest = MessageDigest.getInstance("SHA-256");
        final byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        final StringBuilder hexString = new StringBuilder(hash.length * 2);
        for (final byte b : hash) {
            final String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) {
                hexString.append('0');
            }
            hexString.append(hex);
        }
        return hexString.toString();
    }
}
