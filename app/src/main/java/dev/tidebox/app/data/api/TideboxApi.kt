package dev.tidebox.app.data.api

import kotlinx.serialization.json.JsonObject
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HEAD
import retrofit2.http.HTTP
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/**
 * The Tidebox mobile API (docs/mobile-api.md). Paths are relative to the
 * server base URL (which always ends with "/" inside Retrofit). Request bodies
 * are built as [JsonObject] so that "absent" and "null" stay distinct
 * (merge patches, `target_id: null` for the root).
 *
 * Every call returns [Response]; use [dev.tidebox.app.core.apiCall] to turn
 * error answers into [dev.tidebox.app.core.ApiException].
 */
interface TideboxApi {

    // ---- pairing / device ----
    @POST("api/v1/devices/pair")
    suspend fun pair(@Body body: JsonObject): Response<PairResponse>

    @GET("api/v1/capabilities")
    suspend fun capabilities(): Response<Capabilities>

    /**
     * 200 with the newest release of this app id, 204 (null body) when none is
     * published (`app_updates`). Servers up to 0.5.0 ignore the id and answer
     * with whatever they have.
     */
    @GET("api/v1/app/android/latest")
    suspend fun latestAndroidRelease(@Query("package") packageName: String): Response<AppRelease>

    @GET("api/v1/me")
    suspend fun me(): Response<MeResponse>

    @GET("api/v1/storage")
    suspend fun storage(): Response<StorageInfo>

    @PATCH("api/v1/devices/current")
    suspend fun renameDevice(@Body body: JsonObject): Response<DeviceResponse>

    @DELETE("api/v1/devices/current")
    suspend fun unpair(): Response<Unit>

    @GET("api/v1/devices/current/settings")
    suspend fun deviceSettings(): Response<DeviceSettingsResponse>

    @PATCH("api/v1/devices/current/settings")
    suspend fun patchDeviceSettings(@Body body: JsonObject): Response<DeviceSettingsResponse>

    // ---- appearance (capability appearance_sync) ----
    @GET("api/v1/appearance")
    suspend fun appearance(): Response<AppearanceResponse>

    /** Body `{appearance}`: "system", "light" or "dark" (422 for anything else). */
    @PUT("api/v1/appearance")
    suspend fun setAppearance(@Body body: JsonObject): Response<AppearanceResponse>

    // ---- quick sign-in ----
    @GET("api/v1/login-requests/pending")
    suspend fun pendingLoginRequests(): Response<PendingLoginRequests>

    @GET("api/v1/login-requests/{secret}")
    suspend fun loginRequest(@Path("secret") secret: String): Response<LoginRequestDetail>

    @POST("api/v1/login-requests/{key}/approve")
    suspend fun approveLoginRequest(@Path("key") secretOrId: String, @Body body: JsonObject): Response<LoginRequestDetail>

    @POST("api/v1/login-requests/{key}/deny")
    suspend fun denyLoginRequest(@Path("key") secretOrId: String): Response<LoginRequestDetail>

    // ---- browse ----
    @GET("api/v1/folders/{id}/children")
    suspend fun children(
        @Path("id") folderId: String,
        @Query("sort") sort: String? = null,
        @Query("type") type: String? = null,
        @Query("limit") limit: Int? = null,
        @Query("cursor") cursor: String? = null,
        /** "hide" with [Feature.FILES_WITHOUT_MEDIA] (no photos and videos); null lists everything. */
        @Query("media") media: String? = null,
    ): Response<ChildrenPage>

    @GET("api/v1/files/{id}")
    suspend fun file(@Path("id") id: String): Response<ItemResponse>

    @GET("api/v1/files/{id}/path")
    suspend fun path(@Path("id") id: String): Response<PathResponse>

    @GET("api/v1/search")
    suspend fun search(
        @Query("q") q: String? = null,
        @Query("type") type: String? = null,
        @Query("date") date: String? = null,
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("size") size: String? = null,
        @Query("starred") starred: Boolean? = null,
        @Query("sort") sort: String? = null,
        @Query("limit") limit: Int? = null,
        @Query("cursor") cursor: String? = null,
        /** 1 with [Feature.PEOPLE_SHARING]: also items in folders shared with the account (by name). */
        @Query("shared") shared: Int? = null,
    ): Response<ItemsPage>

    /** What other accounts shared with this one (people_sharing), newest share first. */
    @GET("api/v1/shared")
    suspend fun shared(@Query("limit") limit: Int? = null, @Query("cursor") cursor: String? = null): Response<ItemsPage>

    @GET("api/v1/recent")
    suspend fun recent(@Query("limit") limit: Int? = null, @Query("cursor") cursor: String? = null): Response<ItemsPage>

    @GET("api/v1/starred")
    suspend fun starred(@Query("limit") limit: Int? = null, @Query("cursor") cursor: String? = null): Response<ItemsPage>

    // ---- manage ----
    @POST("api/v1/folders")
    suspend fun createFolder(@Body body: JsonObject): Response<ItemResponse>

    @POST("api/v1/folders/ensure")
    suspend fun ensureFolders(@Body body: JsonObject): Response<EnsureFoldersResponse>

    /** Rename and/or star: body `{name?, is_starred?}`. */
    @PATCH("api/v1/files/{id}")
    suspend fun updateFile(
        @Path("id") id: String,
        @Body body: JsonObject,
        @Header("If-Match") ifMatch: String? = null,
    ): Response<ItemResponse>

    @POST("api/v1/files/move")
    suspend fun move(@Body body: JsonObject): Response<MoveResult>

    @POST("api/v1/files/copy")
    suspend fun copy(@Body body: JsonObject): Response<CopyResult>

    @GET("api/v1/copy-jobs")
    suspend fun copyJobs(): Response<CopyJobsResponse>

    @DELETE("api/v1/copy-jobs/{id}")
    suspend fun dismissCopyJob(@Path("id") id: String): Response<JsonObject>

    @POST("api/v1/files/trash")
    suspend fun trash(@Body body: JsonObject): Response<TrashResult>

    @GET("api/v1/trash")
    suspend fun trashList(@Query("limit") limit: Int? = null, @Query("cursor") cursor: String? = null): Response<TrashPage>

    @POST("api/v1/trash/restore")
    suspend fun restore(@Body body: JsonObject): Response<RestoreResult>

    @POST("api/v1/trash/delete")
    suspend fun deleteForever(@Body body: JsonObject): Response<DeleteResult>

    @DELETE("api/v1/trash")
    suspend fun emptyTrash(): Response<EmptyTrashResult>

    @POST("api/v1/files/{id}/links")
    suspend fun signedLink(@Path("id") id: String, @Body body: JsonObject): Response<SignedLink>

    // ---- versions ----
    @GET("api/v1/files/{id}/versions")
    suspend fun versions(@Path("id") id: String): Response<VersionsResponse>

    @POST("api/v1/files/{id}/versions/{version}/restore")
    suspend fun restoreVersion(@Path("id") id: String, @Path("version") version: Int): Response<RestoreVersionResponse>

    @POST("api/v1/files/lookup")
    suspend fun lookup(@Body body: JsonObject): Response<LookupResponse>

    // ---- uploads ----
    @POST("api/v1/uploads/check")
    suspend fun uploadCheck(@Body body: JsonObject): Response<UploadCheckResponse>

    @POST("api/v1/uploads")
    suspend fun openUpload(@Body body: JsonObject): Response<UploadSession>

    @PATCH("api/v1/uploads/{id}")
    suspend fun uploadChunk(
        @Path("id") id: String,
        @Header("Upload-Offset") offset: Long,
        @Body chunk: RequestBody,
    ): Response<UploadSession>

    @GET("api/v1/uploads/{id}")
    suspend fun uploadStatus(@Path("id") id: String): Response<UploadSession>

    @HEAD("api/v1/uploads/{id}")
    suspend fun uploadHead(@Path("id") id: String): Response<Void>

    @POST("api/v1/uploads/{id}/finalize")
    suspend fun finalizeUpload(@Path("id") id: String): Response<UploadSession>

    @HTTP(method = "DELETE", path = "api/v1/uploads/{id}")
    suspend fun cancelUpload(@Path("id") id: String): Response<Unit>

    // ---- changes ----
    @GET("api/v1/changes")
    suspend fun changes(
        @Query("since") since: String? = null,
        @Query("limit") limit: Int? = null,
        @Query("with_ancestors") withAncestors: Boolean? = null,
    ): Response<ChangesResponse>

    // ---- shares ----
    @GET("api/v1/shares")
    suspend fun shares(@Query("limit") limit: Int? = null, @Query("cursor") cursor: String? = null): Response<SharesPage>

    @GET("api/v1/files/{id}/shares")
    suspend fun fileShares(@Path("id") id: String): Response<FileSharesResponse>

    @POST("api/v1/shares")
    suspend fun createShare(@Body body: JsonObject): Response<ShareResponse>

    @PATCH("api/v1/shares/{id}")
    suspend fun updateShare(@Path("id") id: String, @Body body: JsonObject): Response<ShareResponse>

    @DELETE("api/v1/shares/{id}")
    suspend fun deleteShare(@Path("id") id: String): Response<JsonObject>

    // ---- photos and albums ----
    @GET("api/v1/photos")
    suspend fun photos(
        @Query("kind") kind: String? = null,
        @Query("limit") limit: Int? = null,
        @Query("cursor") cursor: String? = null,
    ): Response<PhotosPage>

    @GET("api/v1/photos/places")
    suspend fun photoPlaces(): Response<PlacesResponse>

    @GET("api/v1/photos/map")
    suspend fun photoMap(): Response<PhotoMapResponse>

    @GET("api/v1/photos/auto-albums")
    suspend fun autoAlbums(): Response<AutoAlbumsResponse>

    @GET("api/v1/photos/auto-albums/{key}/items")
    suspend fun autoAlbumItems(
        @Path("key") key: String,
        @Query("limit") limit: Int? = null,
        @Query("cursor") cursor: String? = null,
    ): Response<AlbumItemsPage>

    @GET("api/v1/albums")
    suspend fun albums(): Response<AlbumsResponse>

    @GET("api/v1/albums/{id}/items")
    suspend fun albumItems(
        @Path("id") id: String,
        @Query("limit") limit: Int? = null,
        @Query("cursor") cursor: String? = null,
    ): Response<AlbumItemsPage>

    // ---- people (capability people) ----
    @GET("api/v1/people")
    suspend fun people(): Response<PeopleResponse>

    @GET("api/v1/people/{id}")
    suspend fun person(@Path("id") id: Long): Response<PersonResponse>

    @GET("api/v1/people/{id}/photos")
    suspend fun personPhotos(
        @Path("id") id: Long,
        @Query("limit") limit: Int? = null,
        @Query("cursor") cursor: String? = null,
    ): Response<PersonPhotosPage>

    @GET("api/v1/people/{id}/faces")
    suspend fun personFaces(@Path("id") id: Long): Response<FacesResponse>

    @PATCH("api/v1/people/{id}")
    suspend fun updatePerson(@Path("id") id: Long, @Body body: JsonObject): Response<PersonResponse>

    @POST("api/v1/people/merge")
    suspend fun mergePeople(@Body body: JsonObject): Response<PersonResponse>

    @POST("api/v1/people/{id}/faces/move")
    suspend fun moveFaces(@Path("id") id: Long, @Body body: JsonObject): Response<MoveFacesResult>

    // ---- photo cleanup (capability photo_cleanup) ----
    @GET("api/v1/photos/bursts")
    suspend fun bursts(
        @Query("tier") tier: String? = null,
        @Query("limit") limit: Int? = null,
        @Query("cursor") cursor: String? = null,
    ): Response<BurstsPage>

    @POST("api/v1/photos/bursts/dismiss")
    suspend fun dismissBurst(@Body body: JsonObject): Response<BurstDismissResult>

    @POST("api/v1/photos/bursts/undismiss")
    suspend fun undismissBurst(@Body body: JsonObject): Response<JsonObject>

    // ---- raw bytes (streaming) ----
    @Streaming
    @GET
    suspend fun download(
        @retrofit2.http.Url url: String,
        @Header("Range") range: String? = null,
        @Header("If-Range") ifRange: String? = null,
    ): Response<ResponseBody>
}
