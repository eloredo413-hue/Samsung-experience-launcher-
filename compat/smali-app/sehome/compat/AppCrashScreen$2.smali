.class Lsehome/compat/AppCrashScreen$2;
.super Ljava/lang/Object;
.source "AppCrashScreen.java"

# interfaces
.implements Landroid/view/View$OnClickListener;


# annotations
.annotation system Ldalvik/annotation/EnclosingMethod;
    value = Lsehome/compat/AppCrashScreen;->onCreate(Landroid/os/Bundle;)V
.end annotation

.annotation system Ldalvik/annotation/InnerClass;
    accessFlags = 0x0
    name = null
.end annotation


# instance fields
.field final synthetic this$0:Lsehome/compat/AppCrashScreen;


# direct methods
.method constructor <init>(Lsehome/compat/AppCrashScreen;)V
    .registers 2

    .prologue
    .line 53
    iput-object p1, p0, Lsehome/compat/AppCrashScreen$2;->this$0:Lsehome/compat/AppCrashScreen;

    invoke-direct {p0}, Ljava/lang/Object;-><init>()V

    return-void
.end method


# virtual methods
.method public onClick(Landroid/view/View;)V
    .registers 3

    .prologue
    .line 54
    iget-object v0, p0, Lsehome/compat/AppCrashScreen$2;->this$0:Lsehome/compat/AppCrashScreen;

    invoke-virtual {v0}, Lsehome/compat/AppCrashScreen;->finishAndRemoveTask()V

    return-void
.end method
