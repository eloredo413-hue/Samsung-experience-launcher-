.class public final Lsehome/compat/AskPerms;
.super Ljava/lang/Object;
.source "AskPerms.java"

# interfaces
.implements Landroid/app/Application$ActivityLifecycleCallbacks;


# static fields
.field private static asked:Z


# direct methods
.method public constructor <init>()V
    .registers 1

    .prologue
    .line 21
    invoke-direct {p0}, Ljava/lang/Object;-><init>()V

    return-void
.end method

.method static install(Landroid/content/Context;)V
    .registers 3

    .prologue
    .line 25
    sget v0, Landroid/os/Build$VERSION;->SDK_INT:I

    const/16 v1, 0x17

    if-lt v0, v1, :cond_a

    instance-of v0, p0, Landroid/app/Application;

    if-nez v0, :cond_b

    .line 27
    :cond_a
    :goto_a
    return-void

    .line 26
    :cond_b
    check-cast p0, Landroid/app/Application;

    new-instance v0, Lsehome/compat/AskPerms;

    invoke-direct {v0}, Lsehome/compat/AskPerms;-><init>()V

    invoke-virtual {p0, v0}, Landroid/app/Application;->registerActivityLifecycleCallbacks(Landroid/app/Application$ActivityLifecycleCallbacks;)V

    goto :goto_a
.end method


# virtual methods
.method public onActivityCreated(Landroid/app/Activity;Landroid/os/Bundle;)V
    .registers 3

    .prologue
    .line 53
    return-void
.end method

.method public onActivityDestroyed(Landroid/app/Activity;)V
    .registers 2

    .prologue
    .line 58
    return-void
.end method

.method public onActivityPaused(Landroid/app/Activity;)V
    .registers 2

    .prologue
    .line 55
    return-void
.end method

.method public onActivityResumed(Landroid/app/Activity;)V
    .registers 10

    .prologue
    const/4 v7, 0x1

    const/4 v0, 0x0

    .line 30
    sget-boolean v1, Lsehome/compat/AskPerms;->asked:Z

    if-eqz v1, :cond_7

    .line 51
    :cond_6
    :goto_6
    return-void

    .line 31
    :cond_7
    sput-boolean v7, Lsehome/compat/AskPerms;->asked:Z

    .line 33
    :try_start_9
    invoke-virtual {p1}, Landroid/app/Activity;->getPackageManager()Landroid/content/pm/PackageManager;

    move-result-object v1

    .line 34
    invoke-virtual {p1}, Landroid/app/Activity;->getPackageName()Ljava/lang/String;

    move-result-object v2

    const/16 v3, 0x1000

    invoke-virtual {v1, v2, v3}, Landroid/content/pm/PackageManager;->getPackageInfo(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;

    move-result-object v2

    .line 35
    iget-object v3, v2, Landroid/content/pm/PackageInfo;->requestedPermissions:[Ljava/lang/String;

    if-eqz v3, :cond_6

    .line 36
    new-instance v3, Ljava/util/ArrayList;

    invoke-direct {v3}, Ljava/util/ArrayList;-><init>()V

    .line 37
    iget-object v2, v2, Landroid/content/pm/PackageInfo;->requestedPermissions:[Ljava/lang/String;

    array-length v4, v2

    :goto_23
    if-ge v0, v4, :cond_41

    aget-object v5, v2, v0

    .line 38
    invoke-virtual {p1, v5}, Landroid/app/Activity;->checkSelfPermission(Ljava/lang/String;)I
    :try_end_2a
    .catch Ljava/lang/Throwable; {:try_start_9 .. :try_end_2a} :catch_3f

    move-result v6

    if-nez v6, :cond_30

    .line 37
    :cond_2d
    :goto_2d
    add-int/lit8 v0, v0, 0x1

    goto :goto_23

    .line 41
    :cond_30
    const/4 v6, 0x0

    :try_start_31
    invoke-virtual {v1, v5, v6}, Landroid/content/pm/PackageManager;->getPermissionInfo(Ljava/lang/String;I)Landroid/content/pm/PermissionInfo;
    :try_end_34
    .catch Landroid/content/pm/PackageManager$NameNotFoundException; {:try_start_31 .. :try_end_34} :catch_56
    .catch Ljava/lang/Throwable; {:try_start_31 .. :try_end_34} :catch_3f

    move-result-object v6

    .line 45
    :try_start_35
    iget v6, v6, Landroid/content/pm/PermissionInfo;->protectionLevel:I

    and-int/lit8 v6, v6, 0xf

    .line 46
    if-ne v6, v7, :cond_2d

    invoke-virtual {v3, v5}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z

    goto :goto_2d

    .line 49
    :catch_3f
    move-exception v0

    goto :goto_6

    .line 48
    :cond_41
    invoke-virtual {v3}, Ljava/util/ArrayList;->isEmpty()Z

    move-result v0

    if-nez v0, :cond_6

    const/4 v0, 0x0

    new-array v0, v0, [Ljava/lang/String;

    invoke-virtual {v3, v0}, Ljava/util/ArrayList;->toArray([Ljava/lang/Object;)[Ljava/lang/Object;

    move-result-object v0

    check-cast v0, [Ljava/lang/String;

    const/16 v1, 0x5e5e

    invoke-virtual {p1, v0, v1}, Landroid/app/Activity;->requestPermissions([Ljava/lang/String;I)V
    :try_end_55
    .catch Ljava/lang/Throwable; {:try_start_35 .. :try_end_55} :catch_3f

    goto :goto_6

    .line 42
    :catch_56
    move-exception v5

    goto :goto_2d
.end method

.method public onActivitySaveInstanceState(Landroid/app/Activity;Landroid/os/Bundle;)V
    .registers 3

    .prologue
    .line 57
    return-void
.end method

.method public onActivityStarted(Landroid/app/Activity;)V
    .registers 2

    .prologue
    .line 54
    return-void
.end method

.method public onActivityStopped(Landroid/app/Activity;)V
    .registers 2

    .prologue
    .line 56
    return-void
.end method
